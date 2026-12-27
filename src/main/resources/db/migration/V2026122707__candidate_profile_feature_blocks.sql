-- Complete the candidate profile feature blocks: availability, real view count,
-- work experience, education and certifications. Lists are stored as JSON text.
ALTER TABLE candidate_profiles
    ADD COLUMN open_to_work TINYINT(1) NOT NULL DEFAULT 1,
    ADD COLUMN profile_views INT NOT NULL DEFAULT 0,
    ADD COLUMN work_experiences TEXT NULL,
    ADD COLUMN educations TEXT NULL,
    ADD COLUMN certifications TEXT NULL;
