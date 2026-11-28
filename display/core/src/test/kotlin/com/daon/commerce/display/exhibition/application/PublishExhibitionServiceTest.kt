package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.ExhibitionCheckResult
import com.daon.commerce.display.exhibition.application.dto.PublishExhibitionCommand
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotPublishableException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionProductsUnavailableException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionVersionConflictException
import com.daon.commerce.display.exhibition.application.port.ExhibitionAssemblyPort
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.PAGE_END
import com.daon.commerce.display.exhibition.domain.exhibitionOf
import com.daon.commerce.display.exhibition.domain.sectionOf
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class PublishExhibitionServiceTest :
    DescribeSpec({
        val now: Instant = Instant.parse("2026-12-02T00:00:00Z")
        val clock: Clock = Clock.fixed(now, ZoneOffset.UTC)
        val draft = exhibitionOf(listOf(sectionOf(listOf(1, 2))), status = DisplayStatus.DRAFT, version = 3)
        val command = PublishExhibitionCommand(exhibitionId = 1, expectedVersion = 3)

        fun checkedWith(cardCount: Int, stored: MutableList<Long>): ExhibitionCheckResult {
            return ExhibitionCheckResult(cardCount = cardCount, storeCommitted = { version -> stored += version })
        }

        describe("공개") {
            it("검사는 트랜잭션 밖에서 하고 조건부 커밋이 성공한 뒤에만 검사한 값을 새 버전으로 게시한다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>()
                val stored = mutableListOf<Long>()
                every { repository.find(1) } returns draft
                every { assembly.check(draft) } returns checkedWith(2, stored)
                every { repository.publish(1, 3) } answers {
                    stored.shouldBeEmpty()
                    4
                }
                val service = PublishExhibitionService(repository, assembly, writeHandlerOf(), clock)

                service(command).version shouldBe 4

                stored shouldBe listOf(4L)
            }

            it("expectedVersion이 다르면 order 검사 전에 409다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>(relaxed = true)
                every { repository.find(1) } returns draft.copy(version = 5)
                val service = PublishExhibitionService(repository, assembly, writeHandlerOf(), clock)

                shouldThrow<ExhibitionVersionConflictException> { service(command) }

                verify(exactly = 0) { assembly.check(any()) }
            }

            it("이미 공개 중이거나 종료 시각이 지났으면 409 NOT_PUBLISHABLE이다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>(relaxed = true)
                val service = PublishExhibitionService(repository, assembly, writeHandlerOf(), clock)

                every { repository.find(1) } returns draft.copy(status = DisplayStatus.PUBLISHED)
                shouldThrow<ExhibitionNotPublishableException> { service(command) }

                every { repository.find(1) } returns draft.copy(endAt = now)
                shouldThrow<ExhibitionNotPublishableException> { service(command) }
                (PAGE_END.isAfter(now)) shouldBe true
                verify(exactly = 0) { assembly.check(any()) }
            }

            it("확인했는데 카드가 0장이면 409이고 게시하지 않는다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>(relaxed = true)
                val stored = mutableListOf<Long>()
                every { repository.find(1) } returns draft
                every { assembly.check(draft) } returns checkedWith(0, stored)
                val service = PublishExhibitionService(repository, assembly, writeHandlerOf(), clock)

                shouldThrow<ExhibitionNotPublishableException> { service(command) }

                verify(exactly = 0) { repository.publish(any(), any()) }
                stored.shouldBeEmpty()
            }

            it("order 검사가 실패하면 503 사유 그대로 전파하고 게시하지 않는다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>()
                every { repository.find(1) } returns draft
                every { assembly.check(draft) } throws ExhibitionProductsUnavailableException("order is down")
                val service = PublishExhibitionService(repository, assembly, writeHandlerOf(), clock)

                shouldThrow<ExhibitionProductsUnavailableException> { service(command) }

                verify(exactly = 0) { repository.publish(any(), any()) }
            }

            it("검사 중에 다른 요청이 이겨 조건부 갱신이 0행이면 이유를 가려 409·404를 주고 게시하지 않는다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>()
                val stored = mutableListOf<Long>()
                every { assembly.check(draft) } returns checkedWith(2, stored)
                every { repository.publish(1, 3) } returns null
                val service = PublishExhibitionService(repository, assembly, writeHandlerOf(), clock)

                every { repository.find(1) } returnsMany listOf(draft, draft.copy(version = 4))
                shouldThrow<ExhibitionVersionConflictException> { service(command) }

                every { repository.find(1) } returnsMany listOf(draft, null)
                shouldThrow<ExhibitionNotFoundException> { service(command) }

                every { repository.find(1) } returnsMany listOf(draft, draft.copy(status = DisplayStatus.PUBLISHED))
                shouldThrow<ExhibitionNotPublishableException> { service(command) }

                every { repository.find(1) } returnsMany listOf(draft, draft.copy(endAt = now))
                shouldThrow<ExhibitionNotPublishableException> { service(command) }.message shouldBe
                    "exhibition 1 has ended"

                stored.shouldBeEmpty()
            }

            it("없는 지면은 404다") {
                val repository = mockk<ExhibitionRepository>()
                every { repository.find(1) } returns null
                val service = PublishExhibitionService(repository, mockk(relaxed = true), writeHandlerOf(), clock)

                shouldThrow<ExhibitionNotFoundException> { service(command) }
            }
        }
    })
