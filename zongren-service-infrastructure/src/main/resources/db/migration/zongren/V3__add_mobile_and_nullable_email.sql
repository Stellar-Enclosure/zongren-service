ALTER TABLE zr_customer ALTER COLUMN email DROP NOT NULL;
ALTER TABLE zr_customer ADD COLUMN IF NOT EXISTS phone_e164 VARCHAR(32);
ALTER TABLE zr_customer ADD COLUMN IF NOT EXISTS phone_verified BOOLEAN NOT NULL DEFAULT FALSE;
CREATE UNIQUE INDEX IF NOT EXISTS uk_zr_customer_tenant_phone ON zr_customer (tenant_id, phone_e164);

ALTER TABLE zr_device_session ALTER COLUMN email SET DEFAULT '';
