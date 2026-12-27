-- Add the AI_LIVE call duration feature to the seeded candidate packages.
INSERT INTO service_package_features (package_id, feature, idx)
SELECT p.id, '5 phút phỏng vấn AI Live',
       COALESCE((SELECT MAX(f.idx) FROM (SELECT package_id, idx FROM service_package_features) f
                 WHERE f.package_id = p.id), -1) + 1
FROM service_packages p
WHERE p.name = 'Gói 1 – Free'
  AND NOT EXISTS (
      SELECT 1 FROM service_package_features f
      WHERE f.package_id = p.id AND f.feature LIKE '%phút phỏng vấn AI Live%'
  );

INSERT INTO service_package_features (package_id, feature, idx)
SELECT p.id, '15 phút phỏng vấn AI Live',
       COALESCE((SELECT MAX(f.idx) FROM (SELECT package_id, idx FROM service_package_features) f
                 WHERE f.package_id = p.id), -1) + 1
FROM service_packages p
WHERE p.name = 'Gói 2 – Pro'
  AND NOT EXISTS (
      SELECT 1 FROM service_package_features f
      WHERE f.package_id = p.id AND f.feature LIKE '%phút phỏng vấn AI Live%'
  );

INSERT INTO service_package_features (package_id, feature, idx)
SELECT p.id, '30 phút phỏng vấn AI Live',
       COALESCE((SELECT MAX(f.idx) FROM (SELECT package_id, idx FROM service_package_features) f
                 WHERE f.package_id = p.id), -1) + 1
FROM service_packages p
WHERE p.name = 'Gói 3 – Premium'
  AND NOT EXISTS (
      SELECT 1 FROM service_package_features f
      WHERE f.package_id = p.id AND f.feature LIKE '%phút phỏng vấn AI Live%'
  );
