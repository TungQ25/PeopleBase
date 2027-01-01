-- Contract Documents V1.1. V65 is reserved by the separate Expiration candidate.
-- Independent actions; no role/level/default grants, no schema or storage HOLD release.
INSERT INTO permissions(code,name,module,active,created_by) VALUES
('contract.download_file','Download current contract document','contract',TRUE,'FLYWAY_CONTRACT'),
('contract.upload_file','Upload or replace contract document','contract',TRUE,'FLYWAY_CONTRACT');
