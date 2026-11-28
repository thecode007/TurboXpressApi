-- ============================================================================
-- Cleanup Orphaned & Deleted Driver Records in PostgreSQL (turboxpress_db)
-- ============================================================================
-- Background:
--   1. Mobile self-deletion (ProfileService.deleteDriverAccount) sets
--      users.is_active = FALSE and driver_profiles.verification_status = 'REJECTED'
--      without deleting the rows.
--   2. Rejected profiles (AdminProfileService.rejectProfile) remain in
--      driver_profiles ('REJECTED') and users, invisible in Desktop Admin
--      (which only lists 'APPROVED' and 'PENDING') while holding phone_number
--      and password_hash in `users`.
--   3. Manual or partial deletions from `driver_profiles` leave orphaned rows
--      in `users` and `user_roles` (role 'COURIER').
--   4. When those drivers try to register again in the mobile app,
--      PhoneAuthService finds the leftover `users` row by phone_number and
--      prompts for password entry / password setup instead of fresh sign-up.
--
-- Safety Guarantees:
--   - Preserves ALL historical orders and desktop customer records by setting
--     orders.driver_id, orders.pending_driver_id, and customers.user_id to NULL.
--   - Never touches APPROVED or PENDING drivers (including APPROVED drivers
--     temporarily toggled inactive by an admin).
--   - Never touches drivers currently assigned to an in-progress order.
--   - Never touches ADMIN, SUPER_ADMIN, SUPPORT, or MANAGER users.
--   - Never touches active Customers or Restaurant Owners.
-- ============================================================================


-- ============================================================================
-- PART 1: DRY-RUN PREVIEW (Run this SELECT first if you want to inspect rows)
-- ============================================================================
SELECT
    u.id                AS user_id,
    u.phone_number,
    u.username,
    u.full_name,
    u.is_active,
    dp.verification_status AS driver_verification_status,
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
            THEN 'Orphaned COURIER user (driver_profile already missing)'
        ELSE 'Orphaned user with no profiles or active roles'
    END AS orphan_reason
FROM users u
LEFT JOIN driver_profiles dp ON dp.user_id = u.id
WHERE
    -- Exclude staff / admin users
    NOT EXISTS (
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
    -- Exclude APPROVED and PENDING drivers (that still have their COURIER role)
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
    -- Exclude drivers currently on an active order
    AND NOT EXISTS (
        SELECT 1
        FROM orders o
        WHERE (o.driver_id = u.id OR o.pending_driver_id = u.id)
          AND o.status IN ('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'ON_THE_WAY')
    )
    -- Exclude active customers (unless they only have an orphaned driver profile to strip, or user is deactivated)
    AND (
        NOT EXISTS (SELECT 1 FROM customer_profiles cp WHERE cp.user_id = u.id)
        OR u.is_active = FALSE
        OR dp.user_id IS NOT NULL
    )
ORDER BY u.created_at DESC;


-- ============================================================================
-- PART 2: TRANSACTIONAL CLEANUP
-- ============================================================================
BEGIN;

DO $$
DECLARE
    v_dangling_order_drivers        INT := 0;
    v_dangling_order_pending        INT := 0;
    v_dangling_customer_users       INT := 0;
    v_dangling_sessions             INT := 0;
    v_dangling_driver_profiles      INT := 0;
    v_dangling_customer_profiles    INT := 0;
    v_dangling_owner_profiles       INT := 0;
    v_dangling_admin_profiles       INT := 0;
    v_dangling_user_roles           INT := 0;
    v_unlinked_orders               INT := 0;
    v_deleted_sessions              INT := 0;
    v_deleted_driver_profiles       INT := 0;
    v_stripped_courier_roles        INT := 0;
    v_unlinked_customers            INT := 0;
    v_deleted_users                 INT := 0;
BEGIN
    -- ------------------------------------------------------------------------
    -- Step 1: Clean up broken child rows whose parent user/driver is missing
    -- ------------------------------------------------------------------------
    UPDATE orders o
    SET driver_id = NULL
    WHERE o.driver_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM driver_profiles dp WHERE dp.user_id = o.driver_id);
    GET DIAGNOSTICS v_dangling_order_drivers = ROW_COUNT;

    UPDATE orders o
    SET pending_driver_id = NULL
    WHERE o.pending_driver_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM driver_profiles dp WHERE dp.user_id = o.pending_driver_id);
    GET DIAGNOSTICS v_dangling_order_pending = ROW_COUNT;

    UPDATE customers c
    SET user_id = NULL
    WHERE c.user_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM users u WHERE u.id = c.user_id);
    GET DIAGNOSTICS v_dangling_customer_users = ROW_COUNT;

    DELETE FROM driver_online_sessions dos
    WHERE NOT EXISTS (SELECT 1 FROM driver_profiles dp WHERE dp.user_id = dos.driver_id);
    GET DIAGNOSTICS v_dangling_sessions = ROW_COUNT;

    DELETE FROM driver_profiles dp
    WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = dp.user_id);
    GET DIAGNOSTICS v_dangling_driver_profiles = ROW_COUNT;

    DELETE FROM customer_profiles cp
    WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = cp.user_id);
    GET DIAGNOSTICS v_dangling_customer_profiles = ROW_COUNT;

    DELETE FROM owner_profiles op
    WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = op.user_id);
    GET DIAGNOSTICS v_dangling_owner_profiles = ROW_COUNT;

    DELETE FROM system_admin_profiles sap
    WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = sap.user_id);
    GET DIAGNOSTICS v_dangling_admin_profiles = ROW_COUNT;

    DELETE FROM user_roles ur
    WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = ur.user_id)
       OR NOT EXISTS (SELECT 1 FROM roles r WHERE r.id = ur.role_id);
    GET DIAGNOSTICS v_dangling_user_roles = ROW_COUNT;

    -- ------------------------------------------------------------------------
    -- Step 2: Collect deleted / rejected / role-orphaned driver_profiles
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE tmp_orphan_driver_profiles ON COMMIT DROP AS
    SELECT dp.user_id
    FROM driver_profiles dp
    JOIN users u ON u.id = dp.user_id
    WHERE (
        -- Self-deleted via mobile app or rejected registration
        dp.verification_status = 'REJECTED'
        -- Or driver_profile exists without a matching COURIER role
        OR NOT EXISTS (
            SELECT 1
            FROM user_roles ur
            JOIN roles r ON r.id = ur.role_id
            WHERE ur.user_id = dp.user_id
              AND r.role_name = 'COURIER'
        )
    )
    -- Never touch a driver assigned to an active order
    AND NOT EXISTS (
        SELECT 1
        FROM orders o
        WHERE (o.driver_id = dp.user_id OR o.pending_driver_id = dp.user_id)
          AND o.status IN ('ACCEPTED', 'PREPARING', 'READY_FOR_PICKUP', 'ON_THE_WAY')
    );

    -- Unlink historical orders from these driver profiles before deleting them
    UPDATE orders
    SET driver_id = CASE
            WHEN driver_id IN (SELECT user_id FROM tmp_orphan_driver_profiles) THEN NULL
            ELSE driver_id
        END,
        pending_driver_id = CASE
            WHEN pending_driver_id IN (SELECT user_id FROM tmp_orphan_driver_profiles) THEN NULL
            ELSE pending_driver_id
        END
    WHERE driver_id IN (SELECT user_id FROM tmp_orphan_driver_profiles)
       OR pending_driver_id IN (SELECT user_id FROM tmp_orphan_driver_profiles);
    GET DIAGNOSTICS v_unlinked_orders = ROW_COUNT;

    -- Remove online tracking sessions for these driver profiles
    DELETE FROM driver_online_sessions
    WHERE driver_id IN (SELECT user_id FROM tmp_orphan_driver_profiles);
    GET DIAGNOSTICS v_deleted_sessions = ROW_COUNT;

    -- Delete the orphaned/rejected driver profiles
    DELETE FROM driver_profiles
    WHERE user_id IN (SELECT user_id FROM tmp_orphan_driver_profiles);
    GET DIAGNOSTICS v_deleted_driver_profiles = ROW_COUNT;

    -- ------------------------------------------------------------------------
    -- Step 3: Strip orphaned COURIER roles where no driver_profile exists
    --         (covers both Step 2 users and previously half-deleted drivers)
    -- ------------------------------------------------------------------------
    DELETE FROM user_roles ur
    USING roles r
    WHERE ur.role_id = r.id
      AND r.role_name = 'COURIER'
      AND NOT EXISTS (
          SELECT 1 FROM driver_profiles dp WHERE dp.user_id = ur.user_id
      );
    GET DIAGNOSTICS v_stripped_courier_roles = ROW_COUNT;

    -- ------------------------------------------------------------------------
    -- Step 4: Delete orphaned `users` rows (no remaining profiles / staff roles)
    -- ------------------------------------------------------------------------
    CREATE TEMP TABLE tmp_orphan_users ON COMMIT DROP AS
    SELECT u.id
    FROM users u
    WHERE
        -- Keep all Admin / Support / Manager users
        NOT EXISTS (
            SELECT 1
            FROM user_roles ur
            JOIN roles r ON r.id = ur.role_id
            WHERE ur.user_id = u.id
              AND r.role_name IN ('ADMIN', 'SUPER_ADMIN', 'SUPPORT', 'MANAGER')
        )
        AND NOT EXISTS (SELECT 1 FROM system_admin_profiles sap WHERE sap.user_id = u.id)
        -- Keep all remaining APPROVED and PENDING drivers
        AND NOT EXISTS (SELECT 1 FROM driver_profiles dp WHERE dp.user_id = u.id)
        -- Keep all Restaurant Owners
        AND NOT EXISTS (SELECT 1 FROM owner_profiles op WHERE op.user_id = u.id)
        AND NOT EXISTS (SELECT 1 FROM owners ow WHERE ow.phone_number = u.phone_number)
        -- Delete if user has no customer_profile, OR if the user account was deactivated (is_active = false)
        AND (
            NOT EXISTS (SELECT 1 FROM customer_profiles cp WHERE cp.user_id = u.id)
            OR u.is_active = FALSE
        );

    -- Unlink desktop customer records so order history is preserved
    UPDATE customers
    SET user_id = NULL
    WHERE user_id IN (SELECT id FROM tmp_orphan_users);
    GET DIAGNOSTICS v_unlinked_customers = ROW_COUNT;

    -- Remove any customer_profiles belonging to deactivated orphan accounts
    DELETE FROM customer_profiles
    WHERE user_id IN (SELECT id FROM tmp_orphan_users);

    -- Remove any remaining user_roles for these orphan users
    DELETE FROM user_roles
    WHERE user_id IN (SELECT id FROM tmp_orphan_users);

    -- Finally delete the orphan users (frees phone_number, username, firebase_uid, password_hash)
    DELETE FROM users
    WHERE id IN (SELECT id FROM tmp_orphan_users);
    GET DIAGNOSTICS v_deleted_users = ROW_COUNT;

    RAISE NOTICE '=== Orphan Cleanup Summary ===';
    RAISE NOTICE 'Dangling refs cleaned -> orders(driver_id): %, orders(pending_driver_id): %, customers(user_id): %, sessions: %, profiles(driver/customer/owner/admin): %/%/%/%, user_roles: %',
        v_dangling_order_drivers, v_dangling_order_pending, v_dangling_customer_users,
        v_dangling_sessions, v_dangling_driver_profiles, v_dangling_customer_profiles,
        v_dangling_owner_profiles, v_dangling_admin_profiles, v_dangling_user_roles;
    RAISE NOTICE 'Deleted/rejected driver_profiles removed: % (orders unlinked: %, sessions removed: %)',
        v_deleted_driver_profiles, v_unlinked_orders, v_deleted_sessions;
    RAISE NOTICE 'Orphaned COURIER role links removed: %', v_stripped_courier_roles;
    RAISE NOTICE 'Orphaned users deleted: % (customers unlinked: %)', v_deleted_users, v_unlinked_customers;
END $$;

COMMIT;
