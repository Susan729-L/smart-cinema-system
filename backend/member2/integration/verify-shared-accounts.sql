-- Execute against the SAME MySQL schema used by auth-service and checkin-service.
-- This checks the BCrypt cost without printing the full password hash.
SELECT id, username, role_code, enabled,
       CASE WHEN password_hash LIKE '$2a$12$%' OR password_hash LIKE '$2b$12$%'
            THEN 'BCRYPT_12' ELSE 'CHECK_HASH_FORMAT' END AS hash_format
FROM cinema_user
WHERE username IN ('checker01', 'admin');
-- checker01 must be enabled and CHECKER; ADMIN may also check in per member5's policy.
-- This is verification only; no automatic promotion or password reset.
