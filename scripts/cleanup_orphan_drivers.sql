-- ============================================================================
-- Tombstone Deleted & Orphaned Driver Records in PostgreSQL (turboxpress_db)
-- ============================================================================
-- Approach: Tombstone Old Records
--   - Widens `users.phone_number` (VARCHAR(64)) and `users.username` (VARCHAR(100))
--     so tombstoned identifiers fit safely.
--   - Keeps `users`, `driver_profiles`, and historical `orders.driver_id` intact
--     so past order history, driver names, and analytics remain preserved.
--   - Renames `phone_number` and `username` to `deleted_<shortId>_<epoch>_<old>`,
--     clears `firebase_uid` and `password_hash`, sets `is_active = FALSE`, and
--     removes the `COURIER` role from `user_roles` so deleted drivers can
--     re-register cleanly with their phone number as brand-new accounts.
--   - Idempotent: skips rows already prefixed with `deleted_`.
-- ============================================================================


-- ============================================================================
-- PART 1: DRY-RUN PREVIEW (Optional: run this SELECT first to inspect targets)
-- ============================================================================
SELECT
    u.id                        AS user_id,
    u.phone_number              AS current_phone,
    u.username                  AS current_username,
    u.full_name,
    u.is_active,
    dp.verification_status      AS driver_verification_status,
    COALESCE(
        (SELECT string_agg(r.role_name, ', ' ORDER BY r.role_name)
         FROM user_roles ur
         JOIN roles r ON r.id = ur.role_id
         WHERE ur.user_id = u.id),
        '(none)'
    ) AS roles,
    CASE
        WHEN dp.verification_status = 'REJECTED' AND u.is_active = FALSE
            THEN 'Self-deleted driver account (is_active=false + REJECTED)'
        WHEN dp.verification_status = 'REJECTED'
            THEN 'Rejected driver profile blocking re-registration'
        WHEN dp.user_id IS NOT NULL
            THEN 'Driver profile missing COURIER role'
        WHEN EXISTS (
            SELECT 1 FROM user_roles ur
            JOIN roles r ON r.id = ur.role_id
            WHERE ur.user_id = u.id AND r.role_name = 'COURIER'
        )
            THEN 'Orphaned COURIER user (driver_profile missing)'
        ELSE 'Orphaned user with no profiles or active roles'
    END AS tombstone_reason
FROM users u
LEFT JOIN driver_profiles dp ON dp.user_id = u.id
WHERE
    u.phone_number NOT LIKE 'deleted_%'
    -- Exclude staff / admin users
    AND NOT EXISTS (
        SELECT 1
        FROM user_roles ur
        JOIN roles r ON r.id = ur.role_id
        WHERE ur.user_id = u.id
          AND r.role_name IN ('ADMIN', 'SUPER_ADMIN', 'SUPPORT', 'MANAGER')
    )
    AND NOT EXISTS (SELECT 1 FROM system_admin_profiles sap WHERE sap.user_id = u.id)
    -- Exclude restaurant owners
    AND NOT EXISTS (SELECT 1 FROM owner_profiles op WHERE op.user_id = u.id)
    AND NOT EXISTS (SELECT 1 FROM owners ow WHERE ow.phone_number = u.phone_number)
    -- Exclude APPROVED and PENDING drivers that still hold COURIER
    AND NOT (
        dp.user_id IS NOT NULL
        AND dp.verification_status IN ('APPROVED', 'PENDING')
        AND EXISTS (
            SELECT 1
            FROM user_roles ur
            JOIN roles r ON r.id = ur.role_id
            WHERE ur.user_id = u.id AND r.role_name = 'COURIER'
        )
    )
    -- Exclude drivers currently assigned to an active order
    AND NOT EXISTS (
        SELECT 1
        FROM orders o
        WHERE (o.driver_id = u.id OR o.pending_driver_id = u.id)
          AND o.status IN ('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'ON_THE_WAY')
    )
    -- Exclude active customers (unless user was deactivated or has an orphan driver_profile to strip)
    AND (
        NOT EXISTS (SELECT 1 FROM customer_profiles cp WHERE cp.user_id = u.id)
        OR u.is_active = FALSE
        OR dp.user_id IS NOT NULL
    )
ORDER BY u.created_at DESC;


-- ============================================================================
-- PART 2: TRANSACTIONAL TOMBSTONE MIGRATION
-- ============================================================================
BEGIN;

-- Ensure phone_number and username columns can hold tombstoned values
ALTER TABLE users ALTER COLUMN phone_number TYPE VARCHAR(64);
ALTER TABLE users ALTER COLUMN username TYPE VARCHAR(100);

DO $$
DECLARE
    v_epoch                         BIGINT := EXTRACT(EPOCH FROM NOW())::BIGINT;
    v_dangling_order_drivers        INT := 0;
    v_dangling_order_pending        INT := 0;
    v_dangling_customer_users       INT := 0;
    v_cleared_pending_offers        INT := 0;
    v_tombstoned_driver_profiles    INT := 0;
    v_stripped_courier_roles        INT := 0;
    v_unlinked_customers            INT := 0;
    v_tombstoned_users              INT := 0;
BEGIN
    -- ------------------------------------------------------------------------
    -- Step 1: Repair any truly broken FK links where target row no longer exists
    -- ------------------------------------------------------------------------
    UPDATE orders o
    SET driver_id = NULL
    WHERE o.driver_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM driver_profiles dp WHERE dp.user_id = o.driver_id);
    GET DIAGNOSTICS v_dangling_order_drivers = ROW_COUNT;

    UPDATE orders o
    SET pending_driver_id = NULL,
        pending_driver_requested_at = NULL
    WHERE o.pending_driver_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM driver_profiles dp WHERE dp.user_id = o.pending_driver_id);
    GET DIAGNOSTICS v_dangling_order_pending = ROW_COUNT;

    UPDATE customers c
    SET user_id = NULL
    WHERE c.user_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM users u WHERE u.id = c.user_id);
    GET DIAGNOSTICS v_dangling_customer_users = ROW_COUNT;

    DELETE FROM user_roles ur
    WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = ur.user_id)
       OR NOT EXISTS (SELECT 1 FROM roles r WHERE r.id = ur.role_id);

    -- ------------------------------------------------------------------------
    -- Step 2: Tombstone deleted / rejected / role-orphaned driver_profiles
    --         (Keeps driver_profiles row & orders.driver_id intact for history!)
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE tmp_tombstone_drivers ON COMMIT DROP AS
    SELECT dp.user_id, u.phone_number, u.username
    FROM driver_profiles dp
    JOIN users u ON u.id = dp.user_id
    WHERE u.phone_number NOT LIKE 'deleted_%'
      AND (
          dp.verification_status = 'REJECTED'
          OR NOT EXISTS (
              SELECT 1
              FROM user_roles ur
              JOIN roles r ON r.id = ur.role_id
              WHERE ur.user_id = dp.user_id
                AND r.role_name = 'COURIER'
          )
      )
      AND NOT EXISTS (
          SELECT 1
          FROM orders o
          WHERE (o.driver_id = dp.user_id OR o.pending_driver_id = dp.user_id)
            AND o.status IN ('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'ON_THE_WAY')
      );

    -- Clear only unassigned pending order offers (keep historical orders.driver_id!)
    UPDATE orders
    SET pending_driver_id = NULL,
        pending_driver_requested_at = NULL
    WHERE driver_id IS NULL
      AND pending_driver_id IN (SELECT user_id FROM tmp_tombstone_drivers);
    GET DIAGNOSTICS v_cleared_pending_offers = ROW_COUNT;

    -- Close any open online tracking sessions
    UPDATE driver_online_sessions
    SET ended_at = COALESCE(ended_at, last_heartbeat_at, NOW()),
        duration_seconds = COALESCE(
            duration_seconds,
            GREATEST(0, EXTRACT(EPOCH FROM (COALESCE(last_heartbeat_at, NOW()) - started_at))::BIGINT)
        )
    WHERE driver_id IN (SELECT user_id FROM tmp_tombstone_drivers)
      AND ended_at IS NULL;

    -- Mark driver_profiles as TOMBSTONED while keeping display_name & financial/order links
    UPDATE driver_profiles dp
    SET online_status = 'OFFLINE',
        status = 'IDLE',
        current_location = NULL,
        profile_picture_url = NULL,
        id_document_url = NULL,
        criminal_record_url = NULL,
        verification_status = 'REJECTED',
        admin_note = 'TOMBSTONED (SQL_CLEANUP at ' || NOW()::TEXT || ') | phone=' || td.phone_number || ' | username=' || COALESCE(td.username, '')
    FROM tmp_tombstone_drivers td
    WHERE dp.user_id = td.user_id;
    GET DIAGNOSTICS v_tombstoned_driver_profiles = ROW_COUNT;

    -- ------------------------------------------------------------------------
    -- Step 3: Remove COURIER role from tombstoned drivers & driver_profile-less users
    -- ------------------------------------------------------------------------
    DELETE FROM user_roles ur
    USING roles r
    WHERE ur.role_id = r.id
      AND r.role_name = 'COURIER'
      AND (
          ur.user_id IN (SELECT user_id FROM tmp_tombstone_drivers)
          OR NOT EXISTS (
              SELECT 1 FROM driver_profiles dp WHERE dp.user_id = ur.user_id
          )
      );
    GET DIAGNOSTICS v_stripped_courier_roles = ROW_COUNT;

    -- ------------------------------------------------------------------------
    -- Step 4: Tombstone `users` rows that have no remaining active roles/profiles
    --         (Frees phone_number, username, firebase_uid, and clears password_hash)
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE tmp_tombstone_users ON COMMIT DROP AS
    SELECT u.id
    FROM users u
    WHERE u.phone_number NOT LIKE 'deleted_%'
      -- Protect Admin / Support / Manager users
      AND NOT EXISTS (
          SELECT 1
          FROM user_roles ur
          JOIN roles r ON r.id = ur.role_id
          WHERE ur.user_id = u.id
            AND r.role_name IN ('ADMIN', 'SUPER_ADMIN', 'SUPPORT', 'MANAGER')
      )
      AND NOT EXISTS (SELECT 1 FROM system_admin_profiles sap WHERE sap.user_id = u.id)
      -- Protect active APPROVED and PENDING drivers
      AND NOT EXISTS (
          SELECT 1
          FROM driver_profiles dp
          WHERE dp.user_id = u.id
            AND dp.verification_status IN ('APPROVED', 'PENDING')
      )
      -- Protect Restaurant Owners
      AND NOT EXISTS (SELECT 1 FROM owner_profiles op WHERE op.user_id = u.id)
      AND NOT EXISTS (SELECT 1 FROM owners ow WHERE ow.phone_number = u.phone_number)
      -- Tombstone if no active customer_profile, OR if the user account is already inactive
      AND (
          NOT EXISTS (SELECT 1 FROM customer_profiles cp WHERE cp.user_id = u.id)
          OR u.is_active = FALSE
      );

    -- Unlink desktop Customer.user_id (keeps Customer.phone_number & order history intact)
    UPDATE customers
    SET user_id = NULL
    WHERE user_id IN (SELECT id FROM tmp_tombstone_users);
    GET DIAGNOSTICS v_unlinked_customers = ROW_COUNT;

    -- Strip any remaining roles on users being tombstoned
    DELETE FROM user_roles
    WHERE user_id IN (SELECT id FROM tmp_tombstone_users);

    -- Rewrite unique fields to tombstones & clear credentials
    UPDATE users u
    SET phone_number = LEFT(
            'deleted_' || SUBSTR(REPLACE(u.id, '-', ''), 1, 8) || '_' || v_epoch::TEXT || '_' || u.phone_number,
            64
        ),
        username = LEFT(
            'deleted_' || SUBSTR(REPLACE(u.id, '-', ''), 1, 8) || '_' || v_epoch::TEXT || '_' || COALESCE(u.username, u.phone_number),
            100
        ),
        firebase_uid = NULL,
        password_hash = NULL,
        is_active = FALSE
    WHERE u.id IN (SELECT id FROM tmp_tombstone_users);
    GET DIAGNOSTICS v_tombstoned_users = ROW_COUNT;

    RAISE NOTICE '=== Driver Tombstone Cleanup Summary ===';
    RAISE NOTICE 'Broken FK refs repaired -> orders(driver_id): %, orders(pending_driver_id): %, customers(user_id): %',
        v_dangling_order_drivers, v_dangling_order_pending, v_dangling_customer_users;
    RAISE NOTICE 'Driver profiles tombstoned: % (pending offers cleared: %)',
        v_tombstoned_driver_profiles, v_cleared_pending_offers;
    RAISE NOTICE 'Orphaned COURIER role links removed: %', v_stripped_courier_roles;
    RAISE NOTICE 'Users tombstoned (phone/username/firebaseUid/password freed): % (customers unlinked: %)',
        v_tombstoned_users, v_unlinked_customers;
END $$;

COMMIT;
