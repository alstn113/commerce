package com.commerce.catalog.indexing.infra.opensearch

import com.commerce.catalog.common.infra.opensearch.ProductIndexNames
import com.commerce.catalog.common.infra.opensearch.config.OpenSearchProperties
import com.commerce.catalog.indexing.application.ProductIndex
import com.commerce.catalog.indexing.application.exception.IndexOverloadedException
import com.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import com.commerce.catalog.indexing.application.exception.ReindexFailedException
import com.commerce.catalog.indexing.domain.BuildingIndex
import com.commerce.catalog.indexing.domain.ProductDocument
import com.commerce.catalog.indexing.domain.ProductIndexOutcome
import com.commerce.catalog.indexing.infra.kafka.config.IndexingProperties
import com.commerce.catalog.indexing.infra.opensearch.dto.ProductIndexDocument
import com.github.benmanes.caffeine.cache.Caffeine
import jakarta.json.stream.JsonParser
import org.opensearch.client.json.JsonData
import org.opensearch.client.json.JsonpMapper
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.opensearch._types.OpenSearchException
import org.opensearch.client.opensearch._types.VersionType
import org.opensearch.client.opensearch._types.mapping.TypeMapping
import org.opensearch.client.opensearch.indices.IndexSettings
import org.opensearch.client.transport.httpclient5.ResponseException
import org.slf4j.LoggerFactory
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import java.io.IOException
import java.io.StringReader
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ThreadLocalRandom

@Component
class OpenSearchProductIndexAdapter(
    private val openSearchClient: OpenSearchClient,
    private val openSearchProperties: OpenSearchProperties,
    indexingProperties: IndexingProperties,
    private val clock: Clock,
) : ProductIndex {
    private val log = LoggerFactory.getLogger(javaClass)
    private val reindexTargetExists = Caffeine
        .newBuilder()
        .expireAfterWrite(indexingProperties.reindexTargetCacheTtl)
        .build<String, Boolean>()
    private val creationLock = Any()
    private val settingsJson = ClassPathResource(SETTINGS_RESOURCE).getContentAsString(Charsets.UTF_8)
    private val mappingsJson = ClassPathResource(MAPPINGS_RESOURCE).getContentAsString(Charsets.UTF_8)

    // 왜: 재색인 중에는 어느 worker가 받은 사건이든 새 인덱스에도 같은 버전으로 써야 별칭 교체 뒤에 빠지지 않는다
    override fun index(documents: List<ProductDocument>): ProductIndexOutcome {
        val outcome = bulk(ProductIndexNames.WRITE_ALIAS, documents)
        if (reindexTargetExists.get(ProductIndexNames.REINDEX_TARGET_ALIAS) { alias -> aliasExists(alias) }) {
            bulk(ProductIndexNames.REINDEX_TARGET_ALIAS, documents, requireAlias = true)
        }
        return outcome
    }

    override fun indexInto(indexName: String, documents: List<ProductDocument>): ProductIndexOutcome {
        return bulk(indexName, documents)
    }

    override fun liveIndexName(): String? {
        return call {
            if (!aliasExists(ProductIndexNames.WRITE_ALIAS)) {
                return@call null
            }
            val targets = openSearchClient
                .indices()
                .getAlias { request -> request.name(ProductIndexNames.WRITE_ALIAS) }
                .result()
                .keys
            check(targets.size == 1) { "alias ${ProductIndexNames.WRITE_ALIAS} points at $targets" }
            targets.single()
        }
    }

    override fun buildingIndexes(): List<BuildingIndex> {
        return call {
            val live = liveIndexName()
            val names = indexNames().filter { name -> name != live }
            if (names.isEmpty()) {
                return@call emptyList()
            }
            openSearchClient
                .indices()
                .getMapping { request -> request.index(names) }
                .result()
                .mapNotNull { (name, record) ->
                    val meta = record.mappings().meta()
                    if (meta["state"]?.to(String::class.java) != BUILDING_STATE) {
                        return@mapNotNull null
                    }
                    BuildingIndex(
                        name = name,
                        startedAt = Instant.ofEpochMilli(checkNotNull(meta["startedAt"]).to(Long::class.java)),
                    )
                }
        }
    }

    override fun createBuildingIndex(): String {
        synchronized(creationLock) {
            rejectIndexesNamedLikeAliases()
            val name = nextIndexName()
            if (!createIndex(name)) {
                throw ReindexAlreadyRunningException("index $name already exists")
            }
            return name
        }
    }

    override fun refresh(indexName: String) {
        call { openSearchClient.indices().refresh { request -> request.index(indexName) } }
    }

    override fun documentCount(indexName: String): Long {
        return call { openSearchClient.count { request -> request.index(indexName) }.count() }
    }

    override fun swapLiveIndex(indexName: String): String? {
        return call {
            val previous = liveIndexName()
            openSearchClient.indices().updateAliases { request ->
                if (previous != null) {
                    request
                        .actions { action ->
                            action.remove { remove -> remove.index(previous).alias(ProductIndexNames.WRITE_ALIAS) }
                        }.actions { action ->
                            action.remove { remove -> remove.index(previous).alias(ProductIndexNames.VISIBLE_ALIAS) }
                        }
                }
                request
                    .actions { action ->
                        action.remove { remove ->
                            remove.index(indexName).alias(ProductIndexNames.REINDEX_TARGET_ALIAS).mustExist(false)
                        }
                    }.actions { action ->
                        action.add { add -> add.index(indexName).alias(ProductIndexNames.WRITE_ALIAS) }
                    }.actions { action ->
                        action.add { add ->
                            add
                                .index(indexName)
                                .alias(ProductIndexNames.VISIBLE_ALIAS)
                                .filter { filter ->
                                    filter.term { term ->
                                        term
                                            .field("status")
                                            .value { value -> value.stringValue(ProductIndexNames.VISIBLE_STATUS) }
                                    }
                                }
                        }
                    }
            }
            markReady(indexName)
            previous
        }
    }

    override fun deleteIndex(indexName: String) {
        call { openSearchClient.indices().delete { request -> request.index(indexName) } }
    }

    override fun deleteOutdatedIndexes(retain: Int) {
        call {
            val live = liveIndexName()
            val building = buildingIndexes().map { index -> index.name }.toSet()
            val outdated = indexNames()
                .filter { name -> name != live && name !in building }
                .sortedByDescending { name -> versionOf(name) }
                .drop(retain)
            if (outdated.isNotEmpty()) {
                openSearchClient.indices().delete { request -> request.index(outdated) }
            }
        }
    }

    private fun markReady(indexName: String) {
        try {
            openSearchClient.indices().putMapping { request ->
                request.index(indexName).meta(STATE_KEY, JsonData.of(READY_STATE))
            }
        } catch (exception: OpenSearchException) {
            log.warn("index {} could not be marked ready: {}", indexName, exception.status())
        }
    }

    private fun createIndex(name: String): Boolean {
        val mapper = openSearchClient._transport().jsonpMapper()
        val settings = IndexSettings._DESERIALIZER
            .deserialize(parserOf(settingsJson, mapper), mapper)
            .toBuilder()
            .numberOfReplicas(openSearchProperties.replicas)
            .build()
        val mappings = TypeMapping._DESERIALIZER
            .deserialize(parserOf(mappingsJson, mapper), mapper)
            .toBuilder()
            .meta(STATE_KEY, JsonData.of(BUILDING_STATE))
            .meta(STARTED_AT_KEY, JsonData.of(clock.millis()))
            .build()
        try {
            openSearchClient.indices().create { request ->
                request
                    .index(name)
                    .settings(settings)
                    .mappings(mappings)
                    .aliases(ProductIndexNames.REINDEX_TARGET_ALIAS) { alias -> alias }
            }
            return true
        } catch (exception: OpenSearchException) {
            if (exception.error().type() == "resource_already_exists_exception") {
                return false
            }
            throw unavailable(exception)
        } catch (exception: IOException) {
            throw unavailable(exception)
        }
    }

    private fun rejectIndexesNamedLikeAliases() {
        val aliasNames = listOf(
            ProductIndexNames.WRITE_ALIAS,
            ProductIndexNames.VISIBLE_ALIAS,
            ProductIndexNames.REINDEX_TARGET_ALIAS,
        )
        val taken = call {
            openSearchClient
                .indices()
                .get { request ->
                    request
                        .index(aliasNames)
                        .ignoreUnavailable(true)
                        .allowNoIndices(true)
                }.result()
                .keys
                .filter { name -> name in aliasNames }
        }
        if (taken.isNotEmpty()) {
            throw ReindexFailedException("indexes named $taken exist where the aliases must be")
        }
    }

    private fun aliasExists(alias: String): Boolean {
        return call { openSearchClient.indices().existsAlias { request -> request.name(alias) }.value() }
    }

    private fun indexNames(): List<String> {
        return call {
            openSearchClient
                .indices()
                .get { request ->
                    request.index(ProductIndexNames.INDEX_PATTERN).ignoreUnavailable(true).allowNoIndices(true)
                }.result()
                .keys
                .filter { name -> ProductIndexNames.generationOf(name) != null }
        }
    }

    private fun nextIndexName(): String {
        val highest = indexNames().maxOfOrNull { name -> versionOf(name) } ?: 0
        return "${ProductIndexNames.INDEX_PREFIX}${highest + 1}"
    }

    private fun versionOf(indexName: String): Int {
        return checkNotNull(ProductIndexNames.generationOf(indexName))
    }

    private fun bulk(
        target: String,
        documents: List<ProductDocument>,
        requireAlias: Boolean = false,
    ): ProductIndexOutcome {
        var pending = documents
        var outcome = ProductIndexOutcome.EMPTY
        var attempt = 0
        while (pending.isNotEmpty()) {
            val statuses = send(target, pending, requireAlias)
            val retry = mutableListOf<ProductDocument>()
            var indexed = 0
            var stale = 0
            val rejected = mutableListOf<Long>()
            pending.forEach { document ->
                when (val status = statuses.getValue(document.productId)) {
                    in SUCCESS_STATUSES -> indexed += 1

                    STATUS_VERSION_CONFLICT -> stale += 1

                    STATUS_TOO_MANY_REQUESTS -> retry += document

                    in CLIENT_ERROR_STATUSES -> {
                        if (requireAlias && status == STATUS_NOT_FOUND) {
                            stale += 1
                        } else {
                            log.error("ALERT index rejected product {} with status {}", document.productId, status)
                            rejected += document.productId
                        }
                    }

                    else -> throw IndexUnavailableException("bulk item for ${document.productId} failed with $status")
                }
            }
            outcome += ProductIndexOutcome(indexed = indexed, stale = stale, rejectedProductIds = rejected)
            if (retry.isEmpty()) {
                break
            }
            attempt += 1
            if (attempt > openSearchProperties.bulkRetryAttempts) {
                log.error("ALERT index stayed overloaded for {} documents after {} retries", retry.size, attempt - 1)
                throw IndexOverloadedException(
                    "${retry.size} documents were rejected with 429 after ${attempt - 1} retries",
                )
            }
            pause(attempt)
            pending = retry
        }
        return outcome
    }

    private fun send(target: String, documents: List<ProductDocument>, requireAlias: Boolean): Map<Long, Int> {
        val indexedAt = clock.instant()
        try {
            val response = openSearchClient.bulk { request ->
                if (requireAlias) {
                    request.requireAlias(true)
                }
                documents.forEach { document ->
                    request.operations { operation ->
                        operation.index<ProductIndexDocument> { index ->
                            index
                                .index(target)
                                .id(document.productId.toString())
                                .version(document.version)
                                .versionType(VersionType.External)
                                .document(ProductIndexDocument.of(document, indexedAt))
                        }
                    }
                }
                request
            }
            return response.items().associate { item ->
                checkNotNull(item.id()) { "bulk response item has no id" }.toLong() to item.status()
            }
        } catch (exception: OpenSearchException) {
            if (exception.status() == STATUS_TOO_MANY_REQUESTS) {
                return documents.associate { document -> document.productId to STATUS_TOO_MANY_REQUESTS }
            }
            throw unavailable(exception)
        } catch (exception: ResponseException) {
            if (exception.status() == STATUS_TOO_MANY_REQUESTS) {
                return documents.associate { document -> document.productId to STATUS_TOO_MANY_REQUESTS }
            }
            throw unavailable(exception)
        } catch (exception: IOException) {
            throw unavailable(exception)
        }
    }

    private fun pause(attempt: Int) {
        val ceiling = minOf(
            openSearchProperties.bulkRetryMaxBackoff.toMillis(),
            openSearchProperties.bulkRetryInitialBackoff.toMillis() shl (attempt - 1).coerceAtMost(MAX_SHIFT),
        )
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(ceiling + 1))
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IndexUnavailableException("interrupted while backing off", exception)
        }
    }

    private fun <T> call(block: () -> T): T {
        try {
            return block()
        } catch (exception: OpenSearchException) {
            throw unavailable(exception)
        } catch (exception: IOException) {
            throw unavailable(exception)
        }
    }

    private fun unavailable(exception: Exception): IndexUnavailableException {
        return IndexUnavailableException("the index is unavailable: ${exception.javaClass.simpleName}", exception)
    }

    private fun parserOf(json: String, mapper: JsonpMapper): JsonParser {
        return mapper.jsonProvider().createParser(StringReader(json))
    }

    companion object {
        private const val SETTINGS_RESOURCE = "opensearch/products-settings.json"
        private const val MAPPINGS_RESOURCE = "opensearch/products-mappings.json"
        private const val STATE_KEY = "state"
        private const val STARTED_AT_KEY = "startedAt"
        private const val READY_STATE = "READY"
        private const val BUILDING_STATE = "BUILDING"
        private const val STATUS_NOT_FOUND = 404
        private const val STATUS_VERSION_CONFLICT = 409
        private const val STATUS_TOO_MANY_REQUESTS = 429
        private const val MAX_SHIFT = 20
        private val SUCCESS_STATUSES = 200..299
        private val CLIENT_ERROR_STATUSES = 400..499
    }
}
