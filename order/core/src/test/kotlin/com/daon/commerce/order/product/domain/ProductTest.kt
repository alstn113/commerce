package com.daon.commerce.order.product.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class ProductTest :
    DescribeSpec({
        fun product(status: ProductStatus = ProductStatus.ON_SALE): Product {
            return Product(
                id = 42,
                name = "애플워치 SE",
                category = "cat-017",
                price = 299_000,
                optionNames = listOf("색상", "사이즈"),
                status = status,
                version = 7,
            )
        }

        describe("상품 변경") {
            it("바뀐 값이 없으면 같은 상품을 돌려준다") {
                product().change(ProductChange()) shouldBe product()
                product().change(ProductChange(name = "애플워치 SE", optionNames = listOf("색상", "사이즈"))) shouldBe
                    product()
            }

            it("지정한 값만 바꾸고 대표가와 버전은 건드리지 않는다") {
                val changed = product().change(ProductChange(name = "애플워치 SE2", category = "cat-018"))

                changed shouldBe product().copy(name = "애플워치 SE2", category = "cat-018")
                changed.price shouldBe 299_000
                changed.version shouldBe 7
            }

            it("이름에 제어 문자가 있으면 거절한다") {
                listOf("a\u0000b", "줄\n바꿈", "탭\t", "\u007f삭제", "\u0085다음줄").forEach { name ->
                    shouldThrow<IllegalArgumentException> { product().change(ProductChange(name = name)) }
                }
                product().change(ProductChange(name = "애플 워치 SE 44mm (GPS)")).name shouldBe "애플 워치 SE 44mm (GPS)"
            }

            it("옵션 축 이름은 개수를 지켜 바꾼다") {
                product().change(ProductChange(optionNames = listOf("컬러", "크기"))).optionNames shouldBe
                    listOf("컬러", "크기")
                shouldThrow<IllegalArgumentException> { product().change(ProductChange(optionNames = listOf("컬러"))) }
                shouldThrow<IllegalArgumentException> {
                    product().change(ProductChange(optionNames = listOf("컬러", " ")))
                }
                shouldThrow<IllegalArgumentException> {
                    product().change(
                        ProductChange(optionNames = listOf("컬", "가".repeat(Product.MAX_OPTION_NAME_LENGTH + 1))),
                    )
                }
            }

            it("판매중지와 판매중은 서로 오갈 수 있다") {
                val suspended = product().change(ProductChange(status = ProductStatus.SUSPENDED))
                suspended.isOnSale shouldBe false

                suspended.change(ProductChange(status = ProductStatus.ON_SALE)).isOnSale shouldBe true
            }

            it("삭제된 상품은 다시 바꿀 수 없다") {
                val deleted = product().change(ProductChange(status = ProductStatus.DELETED))
                deleted.isDeleted shouldBe true

                shouldThrow<IllegalStateException> { deleted.change(ProductChange(name = "새 이름")) }
                shouldThrow<IllegalStateException> { deleted.change(ProductChange(status = ProductStatus.ON_SALE)) }
            }

            it("이름·카테고리가 규칙을 어기면 바꾸지 않는다") {
                shouldThrow<IllegalArgumentException> { product().change(ProductChange(name = " ")) }
                shouldThrow<IllegalArgumentException> {
                    product().change(ProductChange(name = "가".repeat(Product.MAX_NAME_LENGTH + 1)))
                }
                shouldThrow<IllegalArgumentException> {
                    product().change(ProductChange(category = "c".repeat(Product.MAX_CATEGORY_LENGTH + 1)))
                }
            }
        }

        describe("판매 상태") {
            it("판매중인 상품만 판매중이고 삭제만 삭제다") {
                ProductStatus.entries.filter { status -> product(status).isOnSale } shouldBe
                    listOf(ProductStatus.ON_SALE)
                ProductStatus.entries.filter { status -> product(status).isDeleted } shouldBe
                    listOf(ProductStatus.DELETED)
            }
        }
    })
