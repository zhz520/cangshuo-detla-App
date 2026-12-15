-- Preserve prior normalized raster copies. Originals are accepted only for
-- the exact authorized A6 invoice registration, never for public media or A15.
ALTER TABLE pcf_document
    ADD COLUMN content_type VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'image/jpeg',
    ADD CONSTRAINT pcf_document_format CHECK (
        content_type='image/jpeg' OR (
            content_type='application/pdf' AND purpose='INVOICE'
            AND source_digest=stored_digest AND LEFT(content,5)=X'255044462D'
        )
    );
