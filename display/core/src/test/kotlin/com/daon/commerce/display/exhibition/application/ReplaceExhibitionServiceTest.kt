package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.ReplaceExhibitionCommand
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionStoreUnavailableException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionVersionConflictException
import com.daon.commerce.display.exhibition.application.exception.InvalidExhibitionException
import com.daon.commerce.display.exhibition.application.port.ExhibitionAssemblyPort
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.Exhibition
import com.daon.commerce.display.exhibition.domain.ExhibitionSection
import com.daon.commerce.display.exhibition.domain.PAGE_END
import com.daon.commerce.display.exhibition.domain.PAGE_START
import com.daon.commerce.display.exhibition.domain.exhibitionOf
import com.daon.commerce.display.exhibition.domain.sectionOf
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.springframework.dao.QueryTimeoutException

class ReplaceExhibitionServiceTest :
    DescribeSpec({
        val previousSections = listOf(sectionOf(listOf(1, 2)))

        fun commandOf(sections: List<ExhibitionSection>, expectedVersion: Long = 7): ReplaceExhibitionCommand {
            return ReplaceExhibitionCommand(
                exhibitionId = 1,
                expectedVersion = expectedVersion,
                title = "바뀐 제목",
                startAt = PAGE_START,
                endAt = PAGE_END,
                sections = sections,
            )
        }

        fun lockedAt(version: Long, minServeVersion: Long = 3): Exhibition {
            return exhibitionOf(previousSections, version = version, minServeVersion = minServeVersion)
        }

        describe("지면 통째 교체") {
            it("노출이 늘기만 하면 floor를 그대로 두고 커밋 뒤에 선제 조립을 요청한다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>(relaxed = true)
                val floor = slot<Long>()
                every { repository.bumpVersion(1, 7) } returns true
                every { repository.find(1) } returns lockedAt(version = 8)
                every { repository.overwrite(any(), capture(floor)) } just runs
                val service = ReplaceExhibitionService(repository, assembly, writeHandlerOf())

                val result = service(commandOf(listOf(sectionOf(listOf(1, 2, 3)))))

                result.version shouldBe 8
                floor.captured shouldBe 3
                verify(exactly = 1) { assembly.refresh(1, 8) }
            }

            it("노출이 줄면 min_serve_version을 새 버전으로 올린다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>(relaxed = true)
                val floor = slot<Long>()
                every { repository.bumpVersion(1, 7) } returns true
                every { repository.find(1) } returns lockedAt(version = 8)
                every { repository.overwrite(any(), capture(floor)) } just runs
                val service = ReplaceExhibitionService(repository, assembly, writeHandlerOf())

                service(commandOf(listOf(sectionOf(listOf(1))))).version shouldBe 8

                floor.captured shouldBe 8
            }

            it("바꾼 내용은 옛 상태와 공개 상태를 이어 받아 새 버전으로 덮어쓴다") {
                val repository = mockk<ExhibitionRepository>()
                val replacement = slot<Exhibition>()
                every { repository.bumpVersion(1, 7) } returns true
                every { repository.find(1) } returns
                    exhibitionOf(previousSections, status = DisplayStatus.SUSPENDED, version = 8)
                every { repository.overwrite(capture(replacement), any()) } just runs
                val service = ReplaceExhibitionService(repository, mockk(relaxed = true), writeHandlerOf())

                service(commandOf(listOf(sectionOf(listOf(5)))))

                replacement.captured.status shouldBe DisplayStatus.SUSPENDED
                replacement.captured.version shouldBe 8
                replacement.captured.title shouldBe "바뀐 제목"
                replacement.captured.sections.single().productIds shouldBe listOf(5L)
            }

            it("expectedVersion이 다르면 409이고 아무것도 덮어쓰지 않고 선제 조립도 없다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>(relaxed = true)
                every { repository.bumpVersion(1, 7) } returns false
                every { repository.find(1) } returns lockedAt(version = 9)
                val service = ReplaceExhibitionService(repository, assembly, writeHandlerOf())

                shouldThrow<ExhibitionVersionConflictException> { service(commandOf(previousSections)) }

                verify(exactly = 0) { repository.overwrite(any(), any()) }
                verify(exactly = 0) { assembly.refresh(any(), any()) }
            }

            it("없는 지면은 404다") {
                val repository = mockk<ExhibitionRepository>()
                every { repository.bumpVersion(1, 7) } returns false
                every { repository.find(1) } returns null
                val service = ReplaceExhibitionService(repository, mockk(relaxed = true), writeHandlerOf())

                shouldThrow<ExhibitionNotFoundException> { service(commandOf(previousSections)) }
            }

            it("한도를 넘으면 저장소를 건드리지 않고 400이다") {
                val repository = mockk<ExhibitionRepository>()
                val service = ReplaceExhibitionService(repository, mockk(relaxed = true), writeHandlerOf())
                val tooMany = (1..13).map { index -> sectionOf(listOf(index.toLong()), sortOrder = index) }

                shouldThrow<InvalidExhibitionException> { service(commandOf(tooMany)) }

                verify(exactly = 0) { repository.bumpVersion(any(), any()) }
            }

            it("저장소 오류는 503이고 선제 조립은 요청하지 않는다") {
                val repository = mockk<ExhibitionRepository>()
                val assembly = mockk<ExhibitionAssemblyPort>(relaxed = true)
                every { repository.bumpVersion(1, 7) } returns true
                every { repository.find(1) } returns lockedAt(version = 8)
                every { repository.overwrite(any(), any()) } throws QueryTimeoutException("down")
                val service = ReplaceExhibitionService(repository, assembly, writeHandlerOf())

                shouldThrow<ExhibitionStoreUnavailableException> { service(commandOf(previousSections)) }

                verify(exactly = 0) { assembly.refresh(any(), any()) }
            }
        }
    })
