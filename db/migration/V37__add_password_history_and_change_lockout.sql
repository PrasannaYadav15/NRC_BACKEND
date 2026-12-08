-- Adds password-history/reuse-prevention + a separate change-password
-- lockout to nr.nrc_users, modeled on KABHI_BACKEND's SecurityController +
-- KabhiUsersEntity (PasswordChangedAt/PrevPasswordHash1/2/
-- ChangePwdFailedAttempts/ChangePwdLockUntil) - ported per explicit request
-- to match KABHI's change-password security module.
--
-- password_changed_at: baseline for the 30-day rotation check in
-- AuthService#login (falls back to created_on for existing accounts that
-- predate this feature).
-- prev_password_hash1/2: last 2 password hashes, checked on change so a user
-- can't immediately cycle back to a recently-used password.
-- change_pwd_failed_attempts / change_pwd_lock_until: lockout specific to
-- wrong "current password" attempts on /changepassword, separate from the
-- login lockout (failed_attempts/lock_until, V3).
--
-- Idempotent: safe to re-run.

IF NOT EXISTS (
    SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = 'nr' AND TABLE_NAME = 'nrc_users' AND COLUMN_NAME = 'password_changed_at'
)
BEGIN
    ALTER TABLE nr.nrc_users ADD password_changed_at DATETIME NULL;
END
GO

IF NOT EXISTS (
    SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = 'nr' AND TABLE_NAME = 'nrc_users' AND COLUMN_NAME = 'prev_password_hash1'
)
BEGIN
    ALTER TABLE nr.nrc_users ADD prev_password_hash1 VARCHAR(255) NULL;
END
GO

IF NOT EXISTS (
    SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = 'nr' AND TABLE_NAME = 'nrc_users' AND COLUMN_NAME = 'prev_password_hash2'
)
BEGIN
    ALTER TABLE nr.nrc_users ADD prev_password_hash2 VARCHAR(255) NULL;
END
GO

IF NOT EXISTS (
    SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = 'nr' AND TABLE_NAME = 'nrc_users' AND COLUMN_NAME = 'change_pwd_failed_attempts'
)
BEGIN
    ALTER TABLE nr.nrc_users ADD change_pwd_failed_attempts INT NOT NULL CONSTRAINT DF_nrc_users_change_pwd_failed_attempts DEFAULT 0;
END
GO

IF NOT EXISTS (
    SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
    WHERE TABLE_SCHEMA = 'nr' AND TABLE_NAME = 'nrc_users' AND COLUMN_NAME = 'change_pwd_lock_until'
)
BEGIN
    ALTER TABLE nr.nrc_users ADD change_pwd_lock_until DATETIME NULL;
END
GO
