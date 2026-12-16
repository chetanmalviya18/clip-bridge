CREATE TABLE clip_items (
    id BIGSERIAL PRIMARY KEY,
    clip_uuid UUID NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    source_device_uuid VARCHAR(64) NOT NULL,
    target_device_uuid VARCHAR(64),
    content_type VARCHAR(20) NOT NULL CHECK (content_type IN ('URL', 'COMMAND', 'CODE', 'IMAGE', 'TEXT')),
    raw_content TEXT NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'UNOPENED' CHECK (status IN ('UNOPENED', 'OPENED', 'APPLIED', 'ARCHIVED')),
    is_pinned BOOLEAN NOT NULL DEFAULT FALSE,
    is_overdue BOOLEAN NOT NULL DEFAULT FALSE,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    search_vector tsvector GENERATED ALWAYS AS (
        to_tsvector(
            'english',
            coalesce(raw_content, '') || ' ' ||
            coalesce(metadata->>'title', '') || ' ' ||
            coalesce(metadata->>'domain', '') || ' ' ||
            coalesce(metadata->>'description', '')
        )
    ) STORED,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    opened_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_clips_user_status_created ON clip_items (user_id, status, created_at DESC);
CREATE INDEX idx_clips_watchdog ON clip_items (status, is_overdue, created_at) WHERE content_type = 'URL';
CREATE INDEX idx_clips_metadata_gin ON clip_items USING GIN (metadata);
CREATE INDEX idx_clips_search_gin ON clip_items USING GIN (search_vector);

CREATE TABLE clip_attachments (
    clip_uuid UUID PRIMARY KEY REFERENCES clip_items(clip_uuid) ON DELETE CASCADE,
    user_id BIGINT NOT NULL,
    mime_type VARCHAR(100) NOT NULL,
    size_bytes INTEGER NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 2097152),
    data BYTEA NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
