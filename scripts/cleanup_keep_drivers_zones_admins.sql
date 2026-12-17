-- ============================================================================
-- Reset Database Script
-- Deletes ALL data EXCEPT:
--   - Delivery zones          (delivery_zones)
--   - Drivers & profiles      (driver_profiles + their users/roles)
--   - System users / admins   (system_admin_profiles, ADMIN/SUPPORT users/roles)
--   - Core lookup/config      (roles, territories, app_settings)
--
-- SAFETY: Always take a backup (pg_dump) before running this script!
-- ============================================================================

BEGIN;

-- 1. Orders & order items
DELETE FROM order_items;
DELETE FROM orders;

-- 2. Restaurant menus, categories, photos, and restaurants
DELETE FROM restaurant_item_photos;
DELETE FROM restaurant_items;
DELETE FROM restaurant_categories;
DELETE FROM restaurants;

-- 3. Owners & owner profiles
DELETE FROM owners;
DELETE FROM owner_profiles;

-- 4. Customers & customer profiles
DELETE FROM customers;
DELETE FROM customer_profiles;

-- (Optional) Uncomment if you also want to clear driver online session history:
-- DELETE FROM driver_online_sessions;

-- 5. Identify users to KEEP (drivers + system admins/support)
CREATE TEMP TABLE keep_users ON COMMIT DROP AS
SELECT DISTINCT id
FROM (
    SELECT user_id AS id FROM driver_profiles
    UNION
    SELECT user_id AS id FROM system_admin_profiles
    UNION
    SELECT ur.user_id AS id
    FROM user_roles ur
    JOIN roles r ON r.id = ur.role_id
    WHERE r.role_name IN ('ADMIN', 'SUPPORT', 'COURIER')
) u;

-- 6. Remove non-kept role assignments (CUSTOMER / MERCHANT) and all roles for removed users
DELETE FROM user_roles ur
WHERE ur.user_id NOT IN (SELECT id FROM keep_users)
   OR ur.role_id IN (
       SELECT id FROM roles WHERE role_name IN ('CUSTOMER', 'MERCHANT')
   );

-- 7. Delete users who are neither drivers nor system users
DELETE FROM users
WHERE id NOT IN (SELECT id FROM keep_users);

-- 8. Reset ID sequences for emptied tables
SELECT setval(pg_get_serial_sequence('orders', 'id'), 1, false)
WHERE pg_get_serial_sequence('orders', 'id') IS NOT NULL;

SELECT setval(pg_get_serial_sequence('order_items', 'id'), 1, false)
WHERE pg_get_serial_sequence('order_items', 'id') IS NOT NULL;

SELECT setval(pg_get_serial_sequence('restaurants', 'id'), 1, false)
WHERE pg_get_serial_sequence('restaurants', 'id') IS NOT NULL;

SELECT setval(pg_get_serial_sequence('restaurant_items', 'id'), 1, false)
WHERE pg_get_serial_sequence('restaurant_items', 'id') IS NOT NULL;

SELECT setval(pg_get_serial_sequence('restaurant_categories', 'id'), 1, false)
WHERE pg_get_serial_sequence('restaurant_categories', 'id') IS NOT NULL;

SELECT setval(pg_get_serial_sequence('customers', 'id'), 1, false)
WHERE pg_get_serial_sequence('customers', 'id') IS NOT NULL;

COMMIT;

-- 9. Verify row counts across all tables
SELECT 'delivery_zones'         AS table_name, COUNT(*) AS row_count FROM delivery_zones
UNION ALL SELECT 'driver_profiles',        COUNT(*) FROM driver_profiles
UNION ALL SELECT 'driver_online_sessions', COUNT(*) FROM driver_online_sessions
UNION ALL SELECT 'system_admin_profiles',  COUNT(*) FROM system_admin_profiles
UNION ALL SELECT 'users',                  COUNT(*) FROM users
UNION ALL SELECT 'user_roles',             COUNT(*) FROM user_roles
UNION ALL SELECT 'roles',                  COUNT(*) FROM roles
UNION ALL SELECT 'territories',            COUNT(*) FROM territories
UNION ALL SELECT 'app_settings',           COUNT(*) FROM app_settings
UNION ALL SELECT 'orders',                 COUNT(*) FROM orders
UNION ALL SELECT 'order_items',            COUNT(*) FROM order_items
UNION ALL SELECT 'restaurants',            COUNT(*) FROM restaurants
UNION ALL SELECT 'restaurant_categories',  COUNT(*) FROM restaurant_categories
UNION ALL SELECT 'restaurant_items',       COUNT(*) FROM restaurant_items
UNION ALL SELECT 'restaurant_item_photos', COUNT(*) FROM restaurant_item_photos
UNION ALL SELECT 'owners',                 COUNT(*) FROM owners
UNION ALL SELECT 'owner_profiles',         COUNT(*) FROM owner_profiles
UNION ALL SELECT 'customers',              COUNT(*) FROM customers
UNION ALL SELECT 'customer_profiles',      COUNT(*) FROM customer_profiles
ORDER BY table_name;
