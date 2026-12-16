ALTER TABLE zr_client_app ADD COLUMN IF NOT EXISTS org_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE zr_client_app ADD COLUMN IF NOT EXISTS dept_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE zr_client_app ADD COLUMN IF NOT EXISTS create_user_id VARCHAR(128) NOT NULL DEFAULT '';

ALTER TABLE zr_customer ADD COLUMN IF NOT EXISTS org_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE zr_customer ADD COLUMN IF NOT EXISTS dept_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE zr_customer ADD COLUMN IF NOT EXISTS create_user_id VARCHAR(128) NOT NULL DEFAULT '';

ALTER TABLE zr_device_session ADD COLUMN IF NOT EXISTS org_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE zr_device_session ADD COLUMN IF NOT EXISTS dept_id BIGINT NOT NULL DEFAULT 0;
ALTER TABLE zr_device_session ADD COLUMN IF NOT EXISTS create_user_id VARCHAR(128) NOT NULL DEFAULT '';

CREATE INDEX IF NOT EXISTS idx_zr_client_app_scope ON zr_client_app (tenant_id, org_id, dept_id);
CREATE INDEX IF NOT EXISTS idx_zr_customer_scope ON zr_customer (tenant_id, org_id, dept_id);
CREATE INDEX IF NOT EXISTS idx_zr_device_session_scope ON zr_device_session (tenant_id, org_id, dept_id);
