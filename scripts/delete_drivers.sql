-- ============================================================================
-- Delete All Drivers and Their Profiles (and dependent records)
-- Deletes:
--   - driver_online_sessions
--   - driver_profiles
--   - COURIER role links in user_roles
--   - driver users (ONLY if they are not owners, system admins/support, or customers)
--
-- Updates:
--   - orders: clears driver_id, pending_driver_id, pending_driver_requested_at,
--             pending_driver_by_admin, and declined_driver_ids
--
-- Keeps:
--   - restaurants, owners & owner_profiles, system admins/support, customers,
--     zones, roles, territories, app_settings, and orders (unlinked from drivers).
--
-- SAFETY: Back up your database (pg_dump) before running this script!
-- ============================================================================

BEGIN;

-- 1. Capture user IDs tied to drivers (driver_profiles + COURIER role)
CREATE TEMP TABLE driver_users ON COMMIT DROP AS
SELECT DISTINCT id
FROM (
    SELECT user_id AS id FROM driver_profiles
    UNION
    SELECT ur.user_id AS id
    FROM user_roles ur
    JOIN roles r ON r.id = ur.role_id
    WHERE r.role_name = 'COURIER'
) du;

-- 2. Clear driver references on orders to avoid FK violations
UPDATE orders
SET driver_id = NULL
WHERE driver_id IS NOT NULL;

UPDATE orders
SET pending_driver_id = NULL,
    pending_driver_requested_at = NULL,
    pending_driver_by_admin = false
WHERE pending_driver_id IS NOT NULL;

UPDATE orders
SET declined_driver_ids = NULL
WHERE declined_driver_ids IS NOT NULL;

-- 3. Delete all driver online sessions
DELETE FROM driver_online_sessions;

-- 4. Delete all driver profiles
DELETE FROM driver_profiles;

-- 5. Remove COURIER role assignments
DELETE FROM user_roles
WHERE role_id IN (SELECT id FROM roles WHERE role_name = 'COURIER');

-- 6. Delete driver users who do not also hold owner, admin/support, or customer profiles/roles
DELETE FROM users u
WHERE u.id IN (SELECT id FROM driver_users)
  AND NOT EXISTS (SELECT 1 FROM owner_profiles op WHERE op.user_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM system_admin_profiles sp WHERE sp.user_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM customer_profiles cp WHERE cp.user_id = u.id)
  AND NOT EXISTS (
      SELECT 1
      FROM user_roles ur
      JOIN roles r ON r.id = ur.role_id
      WHERE ur.user_id = u.id
        AND r.role_name IN ('ADMIN', 'SUPPORT', 'MERCHANT', 'CUSTOMER')
  );

-- 7. Reset ID sequence for emptied driver_online_sessions table
SELECT setval(pg_get_serial_sequence('driver_online_sessions', 'id'), 1, false)
WHERE pg_get_serial_sequence('driver_online_sessions', 'id') IS NOT NULL;

COMMIT;

-- 8. Verify row counts
SELECT 'driver_profiles'                 AS table_name, COUNT(*) AS row_count FROM driver_profiles
UNION ALL SELECT 'driver_online_sessions',              COUNT(*) FROM driver_online_sessions
UNION ALL SELECT 'orders (with driver_id)',             COUNT(*) FROM orders WHERE driver_id IS NOT NULL
UNION ALL SELECT 'orders (with pending_driver_id)',     COUNT(*) FROM orders WHERE pending_driver_id IS NOT NULL
UNION ALL SELECT 'courier user_roles',                  COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE r.role_name = 'COURIER'
ORDER BY table_name;
