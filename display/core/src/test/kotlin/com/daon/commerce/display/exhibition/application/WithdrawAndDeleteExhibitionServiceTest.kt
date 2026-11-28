package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.DeleteExhibitionCommand
import com.daon.commerce.display.exhibition.application.dto.WithdrawExhibitionCommand
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotDeletableException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionStoreUnavailableException
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.exhibitionOf
import com.daon.commerce.display.exhibition.domain.sectionOf
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.dao.QueryTimeoutException

class WithdrawAndDeleteExhibitionServiceTest :
    DescribeSpec({
        describe("철회") {
            it("새 버전을 돌려주고 없는 지면은 404다") {
                val repository = mockk<ExhibitionRepository>()
                val service = WithdrawExhibitionService(repository, writeHandlerOf())

                every { repository.suspend(1) } returns 9
                service(WithdrawExhibitionCommand(1)).version shouldBe 9

                every { repository.suspend(1) } returns null
                shouldThrow<ExhibitionNotFoundException> { service(WithdrawExhibitionCommand(1)) }
            }

            it("저장소 오류는 503이라 성공으로 오인하지 않는다") {
                val repository = mockk<ExhibitionRepository>()
                every { repository.suspend(1) } throws QueryTimeoutException("down")

                shouldThrow<ExhibitionStoreUnavailableException> {
                    WithdrawExhibitionService(repository, writeHandlerOf())(WithdrawExhibitionCommand(1))
                }
            }
        }

        describe("삭제") {
            it("초안이고 버전이 맞으면 지운다") {
                val repository = mockk<ExhibitionRepository>()
                every { repository.deleteDraft(1, 3) } returns true

                DeleteExhibitionService(repository, writeHandlerOf())(DeleteExhibitionCommand(1, 3))
            }

            it("조건이 안 맞으면 있는 지면은 409 NOT_DELETABLE, 없는 지면은 404다") {
                val repository = mockk<ExhibitionRepository>()
                every { repository.deleteDraft(1, 3) } returns false
                val service = DeleteExhibitionService(repository, writeHandlerOf())

                every { repository.find(1) } returns exhibitionOf(listOf(sectionOf(listOf(1))))
                shouldThrow<ExhibitionNotDeletableException> { service(DeleteExhibitionCommand(1, 3)) }

                every { repository.find(1) } returns null
                shouldThrow<ExhibitionNotFoundException> { service(DeleteExhibitionCommand(1, 3)) }
            }
        }
    })
