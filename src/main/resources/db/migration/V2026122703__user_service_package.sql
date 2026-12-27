-- Link each candidate account to the service package bought from the admin catalogue.
ALTER TABLE users
    ADD COLUMN service_package_id BIGINT NULL,
    ADD COLUMN service_package_started_at DATETIME NULL,
    ADD COLUMN service_package_expires_at DATETIME NULL;

ALTER TABLE users
    ADD CONSTRAINT fk_users_service_package
        FOREIGN KEY (service_package_id) REFERENCES service_packages (id)
        ON DELETE SET NULL;
