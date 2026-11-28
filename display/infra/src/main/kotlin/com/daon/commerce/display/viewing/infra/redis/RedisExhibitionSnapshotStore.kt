package com.daon.commerce.display.viewing.infra.redis

import com.daon.commerce.display.viewing.application.exception.SnapshotTooLargeException
import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.domain.SnapshotItem
import com.daon.commerce.display.viewing.domain.SnapshotSaveOutcome
import com.daon.commerce.display.viewing.domain.SnapshotSection
import com.daon.commerce.display.viewing.infra.cache.config.SnapshotCacheProperties
import com.daon.commerce.display.viewing.infra.redis.dto.StoredExhibitionBody
import com.daon.commerce.display.viewing.infra.redis.dto.StoredItem
import com.daon.commerce.display.viewing.infra.redis.dto.StoredSection
import org.slf4j.LoggerFactory
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Component
class RedisExhibitionSnapshotStore(
    private val stringRedisTemplate: StringRedisTemplate,
    private val objectMapper: ObjectMapper,
    private val snapshotCacheProperties: SnapshotCacheProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun find(exhibitionId: Long): ExhibitionSnapshot? {
        val fields = stringRedisTemplate
            .opsForHash<String, String>()
            .entries(ExhibitionRedisKeys.snapshot(exhibitionId))
        val version = fields[VERSION] ?: return null
        val observedAt = fields[OBSERVED_AT] ?: return null
        val softUntil = fields[SOFT_UNTIL] ?: return null
        val body = fields[BODY] ?: return null
        try {
            val stored = objectMapper.readValue(body, StoredExhibitionBody::class.java)
            return ExhibitionSnapshot(
                exhibitionId = stored.exhibitionId,
                title = stored.title,
                startAt = stored.startAt,
                endAt = stored.endAt,
                version = version.toLong(),
                observedAt = Instant.ofEpochMilli(observedAt.toLong()),
                softUntil = Instant.ofEpochMilli(softUntil.toLong()),
                sections = stored.sections.map { section -> sectionOf(section) },
            )
        } catch (exception: JacksonException) {
            log.warn("exhibition snapshot body is unreadable: {}", exception.javaClass.simpleName)
            return null
        }
    }

    fun encode(snapshot: ExhibitionSnapshot): String {
        val body = objectMapper.writeValueAsString(
            StoredExhibitionBody(
                exhibitionId = snapshot.exhibitionId,
                title = snapshot.title,
                startAt = snapshot.startAt,
                endAt = snapshot.endAt,
                sections = snapshot.sections.map { section -> storedOf(section) },
            ),
        )
        val bytes = body.toByteArray(Charsets.UTF_8).size
        if (bytes > snapshotCacheProperties.maxBodyBytes) {
            throw SnapshotTooLargeException(snapshot.exhibitionId, bytes)
        }
        return body
    }

    fun save(snapshot: ExhibitionSnapshot, body: String): SnapshotSaveOutcome {
        val reply = stringRedisTemplate.execute(
            DisplayLuaScripts.saveExhibition,
            listOf(ExhibitionRedisKeys.snapshot(snapshot.exhibitionId)),
            snapshot.version.toString(),
            snapshot.observedAt.toEpochMilli().toString(),
            snapshot.softUntil.toEpochMilli().toString(),
            body,
            snapshotCacheProperties.redisTtl.toMillis().toString(),
        )
        return SnapshotSaveOutcome.valueOf(checkNotNull(reply))
    }

    private fun storedOf(section: SnapshotSection): StoredSection {
        return StoredSection(
            title = section.title,
            startAt = section.startAt,
            endAt = section.endAt,
            items = section.items.map { item ->
                StoredItem(
                    productId = item.productId,
                    name = item.name,
                    price = item.price,
                    soldOut = item.soldOut,
                )
            },
        )
    }

    private fun sectionOf(section: StoredSection): SnapshotSection {
        return SnapshotSection(
            title = section.title,
            startAt = section.startAt,
            endAt = section.endAt,
            items = section.items.map { item ->
                SnapshotItem(
                    productId = item.productId,
                    name = item.name,
                    price = item.price,
                    soldOut = item.soldOut,
                )
            },
        )
    }

    companion object {
        private const val VERSION = "version"
        private const val OBSERVED_AT = "observedAt"
        private const val SOFT_UNTIL = "softUntil"
        private const val BODY = "body"
    }
}
