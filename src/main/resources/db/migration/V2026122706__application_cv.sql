ALTER TABLE applications ADD COLUMN cv_file_name VARCHAR(255) NULL;

CREATE TABLE application_cvs (
    application_id BIGINT NOT NULL PRIMARY KEY,
    content_type VARCHAR(32) NOT NULL,
    content LONGBLOB NOT NULL,
    CONSTRAINT fk_application_cvs_application FOREIGN KEY (application_id) REFERENCES applications(id) ON DELETE CASCADE
);
