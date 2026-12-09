CREATE TABLE exhibitions (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    title             VARCHAR(100) NOT NULL,
    status            VARCHAR(10)  NOT NULL DEFAULT 'DRAFT',
    start_at          DATETIME(6)  NOT NULL,
    end_at            DATETIME(6)  NOT NULL,
    content_version   BIGINT       NOT NULL DEFAULT 1,
    min_serve_version BIGINT       NOT NULL DEFAULT 1,
    created_at        DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at        DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT chk_exhibitions_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'SUSPENDED')),
    CONSTRAINT chk_exhibitions_window CHECK (start_at < end_at),
    CONSTRAINT chk_exhibitions_versions CHECK (min_serve_version >= 1 AND min_serve_version <= content_version),
    KEY idx_exhibitions_status_start_at (status, start_at)
);

CREATE TABLE exhibition_sections (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    exhibition_id  BIGINT       NOT NULL,
    type           VARCHAR(20)  NOT NULL DEFAULT 'PRODUCT_LIST',
    selection_type VARCHAR(10)  NOT NULL DEFAULT 'MANUAL',
    title          VARCHAR(100) NOT NULL,
    sort_order     INT          NOT NULL,
    status         VARCHAR(10)  NOT NULL DEFAULT 'DRAFT',
    start_at       DATETIME(6)  NOT NULL,
    end_at         DATETIME(6)  NOT NULL,
    CONSTRAINT chk_exhibition_sections_type CHECK (type = 'PRODUCT_LIST'),
    CONSTRAINT chk_exhibition_sections_selection_type CHECK (selection_type = 'MANUAL'),
    CONSTRAINT chk_exhibition_sections_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'SUSPENDED')),
    CONSTRAINT chk_exhibition_sections_window CHECK (start_at < end_at),
    CONSTRAINT chk_exhibition_sections_sort_order CHECK (sort_order >= 0),
    KEY idx_exhibition_sections_exhibition_id_sort_order (exhibition_id, sort_order)
);

CREATE TABLE exhibition_section_products (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    section_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    sort_order INT    NOT NULL,
    CONSTRAINT chk_exhibition_section_products_sort_order CHECK (sort_order >= 0),
    UNIQUE KEY uk_exhibition_section_products_section_id_product_id (section_id, product_id)
);
