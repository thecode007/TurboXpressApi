-- ============================================================================
-- Delete All Restaurants and Their Owners (and dependent records)
-- Deletes:
--   - order_items (for orders tied to a restaurant)
--   - orders      (tied to a restaurant)
--   - restaurant_item_photos
--   - restaurant_items
--   - restaurant_categories
--   - restaurants
--   - owners
--   - owner_profiles
--   - MERCHANT role links in user_roles
--   - owner users (ONLY if they are not drivers, system admins/support, or customers)
--
-- Keeps:
--   - drivers & driver_profiles, system admins/support, customers, zones,
--     roles, territories, app_settings, and non-restaurant orders.
--
-- SAFETY: Back up your database (pg_dump) before running this script!
-- ============================================================================

BEGIN;

-- 1. Capture user IDs tied to owners (owner_profiles + owners matching users.phone_number)
CREATE TEMP TABLE owner_users ON COMMIT DROP AS
SELECT DISTINCT id
FROM (
    SELECT user_id AS id FROM owner_profiles
    UNION
    SELECT u.id
    FROM users u
    JOIN owners o ON o.phone_number = u.phone_number
    UNION
    SELECT ur.user_id AS id
    FROM user_roles ur
    JOIN roles r ON r.id = ur.role_id
    WHERE r.role_name = 'MERCHANT'
) ou;

-- 2. Delete orders (and their items) referencing restaurants or restaurant menu items
DELETE FROM order_items
WHERE order_id IN (SELECT id FROM orders WHERE restaurant_id IS NOT NULL)
   OR menu_item_id IN (SELECT id FROM restaurant_items);

DELETE FROM orders
WHERE restaurant_id IS NOT NULL;

-- 3. Delete restaurant menus, photos, and categories
DELETE FROM restaurant_item_photos;
DELETE FROM restaurant_items;
DELETE FROM restaurant_categories;

-- 4. Delete all restaurants
DELETE FROM restaurants;

-- 5. Delete owners & owner profiles
DELETE FROM owners;
DELETE FROM owner_profiles;

-- 6. Remove MERCHANT role assignments
DELETE FROM user_roles
WHERE role_id IN (SELECT id FROM roles WHERE role_name = 'MERCHANT');

-- 7. Delete owner users who do not also hold driver, admin/support, or customer profiles/roles
DELETE FROM users u
WHERE u.id IN (SELECT id FROM owner_users)
  AND NOT EXISTS (SELECT 1 FROM driver_profiles dp WHERE dp.user_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM system_admin_profiles sp WHERE sp.user_id = u.id)
  AND NOT EXISTS (SELECT 1 FROM customer_profiles cp WHERE cp.user_id = u.id)
  AND NOT EXISTS (
      SELECT 1
      FROM user_roles ur
      JOIN roles r ON r.id = ur.role_id
      WHERE ur.user_id = u.id
        AND r.role_name IN ('ADMIN', 'SUPPORT', 'COURIER', 'CUSTOMER')
  );

-- 8. Reset ID sequences for emptied restaurant tables
SELECT setval(pg_get_serial_sequence('restaurants', 'id'), 1, false)
WHERE pg_get_serial_sequence('restaurants', 'id') IS NOT NULL;

SELECT setval(pg_get_serial_sequence('restaurant_items', 'id'), 1, false)
WHERE pg_get_serial_sequence('restaurant_items', 'id') IS NOT NULL;

SELECT setval(pg_get_serial_sequence('restaurant_categories', 'id'), 1, false)
WHERE pg_get_serial_sequence('restaurant_categories', 'id') IS NOT NULL;

COMMIT;

-- 9. Verify row counts
SELECT 'restaurants'              AS table_name, COUNT(*) AS row_count FROM restaurants
UNION ALL SELECT 'restaurant_categories',    COUNT(*) FROM restaurant_categories
UNION ALL SELECT 'restaurant_items',         COUNT(*) FROM restaurant_items
UNION ALL SELECT 'restaurant_item_photos',   COUNT(*) FROM restaurant_item_photos
UNION ALL SELECT 'owners',                   COUNT(*) FROM owners
UNION ALL SELECT 'owner_profiles',           COUNT(*) FROM owner_profiles
UNION ALL SELECT 'orders (with restaurant)', COUNT(*) FROM orders WHERE restaurant_id IS NOT NULL
UNION ALL SELECT 'merchant user_roles',      COUNT(*) FROM user_roles ur JOIN roles r ON r.id = ur.role_id WHERE r.role_name = 'MERCHANT'
ORDER BY table_name;
