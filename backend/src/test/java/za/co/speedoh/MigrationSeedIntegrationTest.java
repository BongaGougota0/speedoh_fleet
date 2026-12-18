package za.co.speedoh;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import za.co.speedoh.entity.User;
import za.co.speedoh.entity.Vehicle;
import za.co.speedoh.repository.CarModelRepository;
import za.co.speedoh.repository.PackageTypeRepository;
import za.co.speedoh.repository.UserRepository;
import za.co.speedoh.repository.VehicleRepository;

import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class MigrationSeedIntegrationTest extends AbstractIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String USER_MODEL_TYPE = "App\\Models\\User";

    private static final List<String> EXPECTED_TABLES = List.of(
            "auto_assignments", "banners", "cancellation_reasons", "car_makes", "car_models",
            "cities", "commissions", "content_pages", "countries", "coupon_user", "coupons",
            "currencies", "days", "delivery_addresses", "delivery_zone_points", "delivery_zones",
            "document_requests", "driver_locations", "earneds", "earning_reports", "earnings",
            "extensions", "faqs", "fees", "firebase_notifications", "fleet_user", "fleet_vehicle",
            "fleets", "loyalty_point_reports", "loyalty_points", "media", "model_has_permissions",
            "model_has_roles", "nav_menus", "onboardings", "order_images", "order_stops", "orders",
            "otps",
            "outstanding_balances", "package_type_pricings", "package_types", "payment_accounts",
            "payment_methods", "payments", "payouts", "permissions", "push_notifications",
            "ratings", "referrals", "refunds", "remittances", "role_has_permissions", "roles",
            "settings", "sms_gateways", "states", "statuses", "subscriptions", "user_tokens",
            "users", "vehicles", "wallet_transactions", "wallets", "working_day_times"
    );

    private static final List<String> EXCLUDED_TABLES = List.of(
            "migrations", "jobs", "failed_jobs", "personal_access_tokens", "password_resets"
    );

    private static final List<String> SEQUENCED_TABLES = List.of(
            "countries", "states", "cities", "currencies", "days", "roles", "car_makes",
            "car_models", "cancellation_reasons", "payment_methods", "package_types",
            "delivery_zones", "delivery_zone_points", "package_type_pricings", "fees", "settings",
            "sms_gateways", "permissions", "users", "fleets", "vehicles", "delivery_addresses",
            "orders", "order_stops", "payments", "commissions"
    );

    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final UserRepository userRepository;
    private final VehicleRepository vehicleRepository;
    private final CarModelRepository carModelRepository;
    private final PackageTypeRepository packageTypeRepository;

    @Autowired
    MigrationSeedIntegrationTest(JdbcTemplate jdbcTemplate,
                                 PasswordEncoder passwordEncoder,
                                 UserRepository userRepository,
                                 VehicleRepository vehicleRepository,
                                 CarModelRepository carModelRepository,
                                 PackageTypeRepository packageTypeRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.userRepository = userRepository;
        this.vehicleRepository = vehicleRepository;
        this.carModelRepository = carModelRepository;
        this.packageTypeRepository = packageTypeRepository;
    }

    @Test
    void v1CreatesAllTables() {
        var tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = 'public' AND table_type = 'BASE TABLE' "
                        + "AND table_name <> 'flyway_schema_history'",
                String.class
        );

        assertThat(tables)
                .hasSize(65)
                .containsExactlyInAnyOrderElementsOf(EXPECTED_TABLES);
        assertThat(tables)
                .doesNotContainAnyElementsOf(EXCLUDED_TABLES);
    }

    @Test
    void v1ConstraintsAndIndexes() {
        var indexUnique = jdbcTemplate.queryForObject(
                "SELECT i.indisunique FROM pg_class c "
                        + "JOIN pg_index i ON i.indexrelid = c.oid "
                        + "WHERE c.relname = 'uq_vehicles_reg_no'",
                Boolean.class
        );
        var indexDefinition = jdbcTemplate.queryForObject(
                "SELECT pg_get_indexdef('uq_vehicles_reg_no'::regclass)",
                String.class
        );
        assertThat(indexUnique).isTrue();
        assertThat(indexDefinition).contains("vehicles").contains("reg_no");

        var citiesFk = jdbcTemplate.queryForMap(
                "SELECT delete_rule, update_rule FROM information_schema.referential_constraints "
                        + "WHERE constraint_schema = 'public' AND constraint_name = 'cities_state_id_foreign'"
        );
        assertThat(citiesFk.get("delete_rule")).isEqualTo("CASCADE");
        assertThat(citiesFk.get("update_rule")).isEqualTo("CASCADE");

        var statesFk = jdbcTemplate.queryForMap(
                "SELECT delete_rule, update_rule FROM information_schema.referential_constraints "
                        + "WHERE constraint_schema = 'public' AND constraint_name = 'states_country_id_foreign'"
        );
        assertThat(statesFk.get("delete_rule")).isEqualTo("CASCADE");
        assertThat(statesFk.get("update_rule")).isEqualTo("CASCADE");

        var orderDriverFk = jdbcTemplate.queryForMap(
                "SELECT delete_rule FROM information_schema.referential_constraints "
                        + "WHERE constraint_schema = 'public' AND constraint_name = 'orders_driver_id_foreign'"
        );
        assertThat(orderDriverFk.get("delete_rule")).isEqualTo("CASCADE");
    }

    @Test
    void v2ReferenceGeography() {
        var country = jdbcTemplate.queryForMap(
                "SELECT name, status FROM countries WHERE id = 1"
        );
        assertThat(country.get("name")).isEqualTo("South Africa");
        assertThat(country.get("status")).isEqualTo("active");

        var provinces = jdbcTemplate.queryForList(
                "SELECT name FROM states WHERE country_id = 1 AND status = 'active' ORDER BY id",
                String.class
        );
        assertThat(provinces).containsExactly(
                "Eastern Cape", "Free State", "Gauteng", "KwaZulu-Natal", "Limpopo",
                "Mpumalanga", "North West", "Northern Cape", "Western Cape"
        );

        var cityCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM cities", Integer.class);
        assertThat(cityCount).isGreaterThanOrEqualTo(20);

        var orphanCities = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM cities c LEFT JOIN states s ON s.id = c.state_id WHERE s.id IS NULL",
                Integer.class
        );
        assertThat(orphanCities).isZero();

        var cityNames = jdbcTemplate.queryForList("SELECT name FROM cities", String.class);
        assertThat(cityNames).contains(
                "Johannesburg", "Pretoria", "Soweto", "Cape Town", "Durban", "Gqeberha",
                "East London", "Bloemfontein", "Polokwane", "Mbombela", "Kimberley",
                "Rustenburg", "Pietermaritzburg", "George", "Stellenbosch", "Mthatha",
                "Mahikeng", "Richards Bay", "Welkom"
        );
    }

    @Test
    void v2CurrenciesDaysRoles() {
        var currency = jdbcTemplate.queryForMap(
                "SELECT name, code, symbol, country_code FROM currencies WHERE id = 1"
        );
        assertThat(currency.get("name")).isEqualTo("South African Rand");
        assertThat(currency.get("code")).isEqualTo("ZAR");
        assertThat(currency.get("symbol")).isEqualTo("R");
        assertThat(currency.get("country_code")).isEqualTo("ZA");

        var days = jdbcTemplate.queryForList("SELECT name FROM days ORDER BY id", String.class);
        assertThat(days).containsExactly(
                "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"
        );

        var roles = jdbcTemplate.queryForList(
                "SELECT name, guard_name FROM roles ORDER BY id"
        );
        assertThat(roles).hasSize(3);
        assertThat(roles.get(0)).containsEntry("name", "admin").containsEntry("guard_name", "web");
        assertThat(roles.get(1)).containsEntry("name", "driver").containsEntry("guard_name", "web");
        assertThat(roles.get(2)).containsEntry("name", "customer").containsEntry("guard_name", "web");
    }

    @Test
    void v2CarCatalogue() {
        var makeCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM car_makes", Integer.class);
        assertThat(makeCount).isEqualTo(25);

        var modelCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM car_models", Integer.class);
        assertThat(modelCount).isGreaterThanOrEqualTo(100);

        var orphanModels = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM car_models cm LEFT JOIN car_makes mk ON mk.id = cm.car_make_id "
                        + "WHERE mk.id IS NULL",
                Integer.class
        );
        assertThat(orphanModels).isZero();

        assertModelMake("Hilux", "Toyota");
        assertModelMake("Polo Vivo", "Volkswagen");
        assertModelMake("Ranger", "Ford");
        assertModelMake("D-Max", "Isuzu");
        assertModelMake("NP200", "Nissan");
    }

    @Test
    void v2PricingAndConfig() {
        var cancellationReasons = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM cancellation_reasons", Integer.class
        );
        assertThat(cancellationReasons).isEqualTo(5);

        var activePaymentMethods = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_methods WHERE is_active = true", Integer.class
        );
        assertThat(activePaymentMethods).isEqualTo(5);

        var cod = jdbcTemplate.queryForMap(
                "SELECT is_cash FROM payment_methods WHERE name = 'Cash on Delivery'"
        );
        assertThat(cod.get("is_cash")).isEqualTo(true);

        var credentialRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_methods WHERE secret_key IS NOT NULL OR public_key IS NOT NULL "
                        + "OR hash_key IS NOT NULL OR webhook_hash IS NOT NULL OR class IS NOT NULL",
                Integer.class
        );
        assertThat(credentialRows).isZero();

        var packageTypes = jdbcTemplate.queryForList(
                "SELECT name FROM package_types WHERE is_active = true ORDER BY in_order",
                String.class
        );
        assertThat(packageTypes).containsExactly(
                "Documents / Envelope", "Parcel", "Small Appliances", "Furniture", "Bulk Cargo"
        );

        var zones = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM delivery_zones WHERE is_active = true", Integer.class
        );
        assertThat(zones).isEqualTo(5);

        var pointCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM delivery_zone_points", Integer.class
        );
        assertThat(pointCount).isEqualTo(15);
        var minPointsPerZone = jdbcTemplate.queryForObject(
                "SELECT MIN(point_count) FROM ("
                        + "SELECT COUNT(*) AS point_count FROM delivery_zone_points GROUP BY delivery_zone_id"
                        + ") zone_points",
                Integer.class
        );
        assertThat(minPointsPerZone).isGreaterThanOrEqualTo(3);

        var pricingCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM package_type_pricings WHERE is_active = true", Integer.class
        );
        assertThat(pricingCount).isEqualTo(25);
        var invalidPricing = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM package_type_pricings "
                        + "WHERE base_price <= 0 OR size_price <= 0 OR distance_price <= 0 "
                        + "OR multiple_stop_fee <= 0",
                Integer.class
        );
        assertThat(invalidPricing).isZero();

        var activePercentageFees = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fees WHERE is_active = true AND percentage = true", Integer.class
        );
        assertThat(activePercentageFees).isGreaterThanOrEqualTo(2);

        var settings = jdbcTemplate.query(
                "SELECT key, value FROM settings",
                rs -> {
                    var map = new HashMap<String, String>();
                    while (rs.next()) {
                        map.put(rs.getString("key"), rs.getString("value"));
                    }
                    return map;
                }
        );
        assertThat(settings)
                .containsEntry("timezone", "Africa/Johannesburg")
                .containsEntry("currency", "ZAR")
                .containsEntry("country", "ZA")
                .containsEntry("locale", "en-ZA")
                .containsEntry("company_name", "Speedoh Fleet")
                .containsEntry("support_phone", "+27 11 555 0123")
                .containsEntry("support_email", "support@speedoh.co.za");

        var gateways = jdbcTemplate.queryForList(
                "SELECT name FROM sms_gateways WHERE is_active = true", String.class
        );
        assertThat(gateways).containsExactlyInAnyOrder("Clickatell", "BulkSMS");

        var permissions = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM permissions", Integer.class);
        assertThat(permissions).isEqualTo(4);
        var rolePermissions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM role_has_permissions", Integer.class
        );
        assertThat(rolePermissions).isZero();
    }

    @Test
    void v3UsersAndRoles() {
        var userCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
        assertThat(userCount).isEqualTo(6);

        var admin = jdbcTemplate.queryForMap(
                "SELECT name, email FROM users WHERE id = 1"
        );
        assertThat(admin.get("name")).isEqualTo("Admin Account");
        assertThat(admin.get("email")).isEqualTo("admin@speedoh.co.za");

        var roleAssignments = jdbcTemplate.queryForList(
                "SELECT role_id, model_id, model_type FROM model_has_roles ORDER BY model_id"
        );
        assertThat(roleAssignments).hasSize(6);
        assertThat(roleAssignments)
                .extracting(row -> row.get("model_type"))
                .containsOnly(USER_MODEL_TYPE);
        assertThat(roleAssignments)
                .extracting(row -> ((Number) row.get("role_id")).longValue(),
                        row -> ((Number) row.get("model_id")).longValue())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(1L, 1L),
                        org.assertj.core.groups.Tuple.tuple(2L, 2L),
                        org.assertj.core.groups.Tuple.tuple(2L, 3L),
                        org.assertj.core.groups.Tuple.tuple(2L, 4L),
                        org.assertj.core.groups.Tuple.tuple(3L, 5L),
                        org.assertj.core.groups.Tuple.tuple(3L, 6L)
                );

        var distinctEmails = jdbcTemplate.queryForObject("SELECT COUNT(DISTINCT email) FROM users", Integer.class);
        var distinctPhones = jdbcTemplate.queryForObject("SELECT COUNT(DISTINCT phone) FROM users", Integer.class);
        var distinctCodes = jdbcTemplate.queryForObject("SELECT COUNT(DISTINCT code) FROM users", Integer.class);
        assertThat(distinctEmails).isEqualTo(6);
        assertThat(distinctPhones).isEqualTo(6);
        assertThat(distinctCodes).isEqualTo(6);

        var invalidPhones = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE phone NOT LIKE '+27%'", Integer.class
        );
        assertThat(invalidPhones).isZero();
        var nonEnglish = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE language <> 'en'", Integer.class
        );
        assertThat(nonEnglish).isZero();
        var inactive = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE is_active = false", Integer.class
        );
        assertThat(inactive).isZero();

        var passwords = jdbcTemplate.queryForList("SELECT password FROM users", String.class);
        assertThat(passwords).hasSize(6);
        assertThat(passwords).allSatisfy(hash -> {
            assertThat(hash).startsWith("$2a$");
            assertThat(passwordEncoder.matches("Speedoh@123", hash)).isTrue();
        });
    }

    @Test
    void v3FleetsAndVehicles() {
        var fleetNames = jdbcTemplate.queryForList("SELECT name FROM fleets ORDER BY id", String.class);
        assertThat(fleetNames).containsExactly("Jozi Freight Solutions", "Cape Route Logistics");

        var invalidFleetPhones = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fleets WHERE phone NOT LIKE '+27%'", Integer.class
        );
        assertThat(invalidFleetPhones).isZero();
        var invalidFleetEmails = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fleets WHERE email IS NULL OR address IS NULL", Integer.class
        );
        assertThat(invalidFleetEmails).isZero();

        var fleetUsers = jdbcTemplate.queryForList(
                "SELECT fleet_id, user_id FROM fleet_user ORDER BY fleet_id, user_id"
        );
        assertThat(fleetUsers).hasSize(5);
        var invalidFleetUsers = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fleet_user fu "
                        + "LEFT JOIN fleets f ON f.id = fu.fleet_id "
                        + "LEFT JOIN users u ON u.id = fu.user_id "
                        + "WHERE f.id IS NULL OR u.id IS NULL",
                Integer.class
        );
        assertThat(invalidFleetUsers).isZero();

        var fleetVehicles = jdbcTemplate.queryForList(
                "SELECT fleet_id, vehicle_id FROM fleet_vehicle ORDER BY fleet_id, vehicle_id"
        );
        assertThat(fleetVehicles).hasSize(5);
        var invalidFleetVehicles = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM fleet_vehicle fv "
                        + "LEFT JOIN fleets f ON f.id = fv.fleet_id "
                        + "LEFT JOIN vehicles v ON v.id = fv.vehicle_id "
                        + "WHERE f.id IS NULL OR v.id IS NULL",
                Integer.class
        );
        assertThat(invalidFleetVehicles).isZero();

        var vehicles = jdbcTemplate.queryForList(
                "SELECT id, car_model_id, driver_id, package_type_id, reg_no, color, is_active, verified "
                        + "FROM vehicles ORDER BY id"
        );
        assertThat(vehicles).hasSize(5);
        assertThat(vehicles)
                .extracting(row -> row.get("reg_no"))
                .containsExactlyInAnyOrder("CA 123-456", "CY 456-789", "BC 12 XY GP", "HN 45 KL GP", "ND 123-456");
        assertThat(vehicles.get(4).get("package_type_id")).isNull();

        var vehiclesWithoutDriverRole = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM vehicles v WHERE NOT EXISTS ("
                        + "SELECT 1 FROM model_has_roles mhr WHERE mhr.model_id = v.driver_id "
                        + "AND mhr.role_id = 2 AND mhr.model_type = ?)",
                Integer.class,
                USER_MODEL_TYPE
        );
        assertThat(vehiclesWithoutDriverRole).isZero();

        var invalidVehicleRefs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM vehicles v "
                        + "LEFT JOIN car_models cm ON cm.id = v.car_model_id "
                        + "LEFT JOIN car_makes mk ON mk.id = cm.car_make_id "
                        + "LEFT JOIN package_types pt ON pt.id = v.package_type_id "
                        + "WHERE cm.id IS NULL OR mk.id IS NULL "
                        + "OR (v.package_type_id IS NOT NULL AND pt.id IS NULL)",
                Integer.class
        );
        assertThat(invalidVehicleRefs).isZero();

        var activeVehicles = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM vehicles WHERE is_active = true", Integer.class
        );
        var verifiedVehicles = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM vehicles WHERE verified = true", Integer.class
        );
        assertThat(activeVehicles).isBetween(1, 4);
        assertThat(verifiedVehicles).isBetween(1, 4);
    }

    @Test
    void v3Addresses() {
        var addressCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM delivery_addresses", Integer.class
        );
        assertThat(addressCount).isGreaterThanOrEqualTo(6);

        var mismatchedCities = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM delivery_addresses a "
                        + "WHERE NOT EXISTS ("
                        + "SELECT 1 FROM cities c JOIN states s ON s.id = c.state_id "
                        + "WHERE c.name = a.city AND s.name = a.state AND s.country_id = 1"
                        + ")",
                Integer.class
        );
        assertThat(mismatchedCities).isZero();

        var nonSaAddresses = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM delivery_addresses WHERE country <> 'South Africa'",
                Integer.class
        );
        assertThat(nonSaAddresses).isZero();

        var invalidCoordinates = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM delivery_addresses "
                        + "WHERE latitude !~ '^-?[0-9]+(\\.[0-9]+)?$' "
                        + "OR longitude !~ '^-?[0-9]+(\\.[0-9]+)?$'",
                Integer.class
        );
        assertThat(invalidCoordinates).isZero();

        var coveredProvinces = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT state) FROM delivery_addresses", Integer.class
        );
        assertThat(coveredProvinces).isGreaterThanOrEqualTo(4);
    }

    @Test
    void v3OrdersConsistency() {
        var orderCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM orders", Integer.class);
        assertThat(orderCount).isEqualTo(5);

        var codes = jdbcTemplate.queryForList("SELECT code FROM orders ORDER BY id", String.class);
        assertThat(codes).containsExactly("SH0001", "SH0002", "SH0003", "SH0004", "SH0005");

        var invalidStatuses = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE payment_status NOT IN "
                        + "('pending','request','review','failed','cancelled','successful')",
                Integer.class
        );
        assertThat(invalidStatuses).isZero();

        var invalidTotal = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE total <> sub_total - discount + delivery_fee",
                Integer.class
        );
        assertThat(invalidTotal).isZero();

        var invalidCommission = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE ABS(commission - ROUND(total * 0.15, 2)) > 0.001",
                Integer.class
        );
        assertThat(invalidCommission).isZero();

        var invalidYears = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE pickup_date IS NULL OR delivery_date IS NULL "
                        + "OR pickup_date < DATE '2026-01-01' OR pickup_date > DATE '2026-12-31' "
                        + "OR delivery_date < DATE '2026-01-01' OR delivery_date > DATE '2026-12-31' "
                        + "OR pickup_time IS NULL OR delivery_time IS NULL",
                Integer.class
        );
        assertThat(invalidYears).isZero();

        var missingDimensions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE weight IS NULL OR width IS NULL "
                        + "OR length IS NULL OR height IS NULL",
                Integer.class
        );
        assertThat(missingDimensions).isZero();

        var invalidRefs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders o "
                        + "LEFT JOIN package_types pt ON pt.id = o.package_type_id "
                        + "LEFT JOIN payment_methods pm ON pm.id = o.payment_method_id "
                        + "LEFT JOIN users u ON u.id = o.user_id "
                        + "WHERE pt.id IS NULL OR pm.id IS NULL OR u.id IS NULL",
                Integer.class
        );
        assertThat(invalidRefs).isZero();

        var nonCustomerUsers = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders o WHERE NOT EXISTS ("
                        + "SELECT 1 FROM model_has_roles mhr WHERE mhr.model_id = o.user_id "
                        + "AND mhr.role_id = 3 AND mhr.model_type = ?)",
                Integer.class,
                USER_MODEL_TYPE
        );
        assertThat(nonCustomerUsers).isZero();

        var nonDriverDrivers = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders o WHERE o.driver_id IS NOT NULL AND NOT EXISTS ("
                        + "SELECT 1 FROM model_has_roles mhr WHERE mhr.model_id = o.driver_id "
                        + "AND mhr.role_id = 2 AND mhr.model_type = ?)",
                Integer.class,
                USER_MODEL_TYPE
        );
        assertThat(nonDriverDrivers).isZero();
    }

    @Test
    void v3StopsPaymentsCommissions() {
        var stopCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_stops", Integer.class);
        assertThat(stopCount).isEqualTo(10);

        var stopsPerOrder = jdbcTemplate.queryForList(
                "SELECT order_id, COUNT(*) AS stop_count, "
                        + "SUM(CASE WHEN is_first THEN 1 ELSE 0 END) AS pickup_count "
                        + "FROM order_stops GROUP BY order_id"
        );
        assertThat(stopsPerOrder).hasSize(5);
        assertThat(stopsPerOrder).allSatisfy(row -> {
            assertThat(((Number) row.get("stop_count")).intValue()).isGreaterThanOrEqualTo(2);
            assertThat(((Number) row.get("pickup_count")).intValue()).isEqualTo(1);
        });

        var invalidStopAddresses = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_stops os "
                        + "LEFT JOIN delivery_addresses da ON da.id = os.stop_id "
                        + "WHERE da.id IS NULL",
                Integer.class
        );
        assertThat(invalidStopAddresses).isZero();

        var invalidStopContacts = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_stops WHERE name IS NULL OR phone IS NULL OR phone NOT LIKE '+27%'",
                Integer.class
        );
        assertThat(invalidStopContacts).isZero();

        var paymentCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payments", Integer.class);
        assertThat(paymentCount).isEqualTo(5);
        var invalidPayments = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payments p JOIN orders o ON o.id = p.order_id "
                        + "WHERE p.amount <> o.total OR p.status <> o.payment_status",
                Integer.class
        );
        assertThat(invalidPayments).isZero();
        var ordersWithoutSinglePayment = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders o WHERE ("
                        + "SELECT COUNT(*) FROM payments p WHERE p.order_id = o.id"
                        + ") <> 1",
                Integer.class
        );
        assertThat(ordersWithoutSinglePayment).isZero();

        var commissionCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM commissions", Integer.class
        );
        assertThat(commissionCount).isEqualTo(5);
        var invalidCommissions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM commissions c JOIN orders o ON o.id = c.order_id "
                        + "WHERE c.admin_commission + c.driver_commission <> o.commission",
                Integer.class
        );
        assertThat(invalidCommissions).isZero();
        var ordersWithoutSingleCommission = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders o WHERE ("
                        + "SELECT COUNT(*) FROM commissions c WHERE c.order_id = o.id"
                        + ") <> 1",
                Integer.class
        );
        assertThat(ordersWithoutSingleCommission).isZero();
    }

    @Test
    void v4PortalSupportSchema() {
        var deliveryStatusColumn = jdbcTemplate.queryForMap(
                "SELECT data_type, character_maximum_length, is_nullable, column_default "
                        + "FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'orders' "
                        + "AND column_name = 'delivery_status'"
        );
        assertThat(deliveryStatusColumn.get("data_type")).isEqualTo("character varying");
        assertThat(((Number) deliveryStatusColumn.get("character_maximum_length")).intValue()).isEqualTo(191);
        assertThat(deliveryStatusColumn.get("is_nullable")).isEqualTo("NO");
        assertThat((String) deliveryStatusColumn.get("column_default")).contains("pending");

        var completedAtColumn = jdbcTemplate.queryForMap(
                "SELECT data_type, is_nullable FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'orders' "
                        + "AND column_name = 'completed_at'"
        );
        assertThat(completedAtColumn.get("data_type")).isEqualTo("timestamp without time zone");
        assertThat(completedAtColumn.get("is_nullable")).isEqualTo("YES");

        var constraintType = jdbcTemplate.queryForObject(
                "SELECT contype FROM pg_constraint WHERE conname = 'chk_orders_delivery_status'",
                String.class
        );
        assertThat(constraintType).isEqualTo("c");
        var constraintDefinition = jdbcTemplate.queryForObject(
                "SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = 'chk_orders_delivery_status'",
                String.class
        );
        assertThat(constraintDefinition)
                .contains("delivery_status")
                .contains("pending")
                .contains("completed");

        var seededDeliveryStatuses = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE delivery_status = 'pending' AND completed_at IS NULL",
                Integer.class
        );
        assertThat(seededDeliveryStatuses).isEqualTo(5);

        var addressNullability = new HashMap<String, String>();
        jdbcTemplate.query(
                "SELECT column_name, is_nullable FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'delivery_addresses' "
                        + "AND column_name IN ('latitude', 'longitude')",
                rs -> {
                    addressNullability.put(rs.getString("column_name"), rs.getString("is_nullable"));
                }
        );
        assertThat(addressNullability)
                .containsEntry("latitude", "YES")
                .containsEntry("longitude", "YES");

        var orderImageColumns = new HashMap<String, HashMap<String, Object>>();
        jdbcTemplate.query(
                "SELECT column_name, data_type, character_maximum_length, is_nullable "
                        + "FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'order_images'",
                rs -> {
                    var details = new HashMap<String, Object>();
                    details.put("data_type", rs.getString("data_type"));
                    details.put("character_maximum_length", rs.getObject("character_maximum_length"));
                    details.put("is_nullable", rs.getString("is_nullable"));
                    orderImageColumns.put(rs.getString("column_name"), details);
                }
        );
        assertThat(orderImageColumns).containsOnlyKeys(
                "id", "order_id", "file_name", "url", "content_type",
                "size_bytes", "created_at", "updated_at"
        );
        assertThat(orderImageColumns.get("file_name").get("character_maximum_length"))
                .isEqualTo(191);
        assertThat(orderImageColumns.get("url").get("character_maximum_length"))
                .isEqualTo(512);
        assertThat(orderImageColumns.get("content_type").get("character_maximum_length"))
                .isEqualTo(191);
        assertThat(orderImageColumns.get("size_bytes").get("data_type")).isEqualTo("bigint");
        assertThat(orderImageColumns.get("url").get("is_nullable")).isEqualTo("NO");

        var orderImagesFk = jdbcTemplate.queryForMap(
                "SELECT delete_rule FROM information_schema.referential_constraints "
                        + "WHERE constraint_schema = 'public' "
                        + "AND constraint_name = 'order_images_order_id_foreign'"
        );
        assertThat(orderImagesFk.get("delete_rule")).isEqualTo("CASCADE");
        var orderImagesIndex = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_indexes WHERE schemaname = 'public' "
                        + "AND indexname = 'order_images_order_id_foreign'",
                Integer.class
        );
        assertThat(orderImagesIndex).isEqualTo(1);

        var driverLocationColumns = new HashMap<String, HashMap<String, Object>>();
        jdbcTemplate.query(
                "SELECT column_name, data_type, numeric_precision, numeric_scale, is_nullable "
                        + "FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = 'driver_locations'",
                rs -> {
                    var details = new HashMap<String, Object>();
                    details.put("data_type", rs.getString("data_type"));
                    details.put("numeric_precision", rs.getObject("numeric_precision"));
                    details.put("numeric_scale", rs.getObject("numeric_scale"));
                    details.put("is_nullable", rs.getString("is_nullable"));
                    driverLocationColumns.put(rs.getString("column_name"), details);
                }
        );
        assertThat(driverLocationColumns).containsOnlyKeys(
                "driver_id", "latitude", "longitude", "updated_at"
        );
        assertThat(driverLocationColumns.get("latitude").get("data_type")).isEqualTo("numeric");
        assertThat(driverLocationColumns.get("latitude").get("numeric_precision"))
                .isEqualTo(10);
        assertThat(driverLocationColumns.get("latitude").get("numeric_scale"))
                .isEqualTo(7);
        assertThat(driverLocationColumns.get("longitude").get("numeric_precision"))
                .isEqualTo(10);
        assertThat(driverLocationColumns.get("longitude").get("numeric_scale"))
                .isEqualTo(7);
        assertThat(driverLocationColumns.get("updated_at").get("is_nullable")).isEqualTo("NO");

        var driverLocationPrimaryKey = jdbcTemplate.queryForList(
                "SELECT kcu.column_name FROM information_schema.table_constraints tc "
                        + "JOIN information_schema.key_column_usage kcu "
                        + "ON tc.constraint_name = kcu.constraint_name "
                        + "WHERE tc.table_schema = 'public' AND tc.table_name = 'driver_locations' "
                        + "AND tc.constraint_type = 'PRIMARY KEY'",
                String.class
        );
        assertThat(driverLocationPrimaryKey).containsExactly("driver_id");

        var driverLocationsFk = jdbcTemplate.queryForMap(
                "SELECT delete_rule FROM information_schema.referential_constraints "
                        + "WHERE constraint_schema = 'public' "
                        + "AND constraint_name = 'driver_locations_driver_id_foreign'"
        );
        assertThat(driverLocationsFk.get("delete_rule")).isEqualTo("CASCADE");

        var sequence = jdbcTemplate.queryForMap(
                "SELECT start_value, increment_by FROM pg_sequences "
                        + "WHERE schemaname = 'public' AND sequencename = 'order_code_seq'"
        );
        assertThat(((Number) sequence.get("start_value")).longValue()).isEqualTo(6L);
        assertThat(((Number) sequence.get("increment_by")).longValue()).isEqualTo(1L);
    }

    @Test
    @Transactional
    void v3SequencesAdvanced() {
        for (var table : SEQUENCED_TABLES) {
            var sequence = jdbcTemplate.queryForObject(
                    "SELECT pg_get_serial_sequence(?, 'id')", String.class, table
            );
            assertThat(sequence).as("sequence for %s", table).isNotNull();
            var lastValue = jdbcTemplate.queryForObject(
                    "SELECT last_value FROM " + sequence, Long.class
            );
            var maxId = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(MAX(id), 0) FROM " + table, Long.class
            );
            assertThat(lastValue).as("last_value for %s", table).isGreaterThanOrEqualTo(maxId);
        }

        var user = new User();
        user.setCode("TST0001");
        user.setName("Sequence Test User");
        user.setEmail("sequence.test@example.co.za");
        user.setPhone("+27820000001");
        user.setPassword("$2a$10$RVv8ZE5xIVHJ5YhveIHc9.6tkP7tkNlfZjUmYgpMepcr7Y.CR1Mjq");
        user.setActive(true);
        user.setOnline(false);
        user.setLanguage("en");
        var savedUser = userRepository.saveAndFlush(user);
        assertThat(savedUser.getId()).isGreaterThan(6L);

        var vehicle = new Vehicle();
        vehicle.setCarModel(carModelRepository.findById(1L).orElseThrow());
        vehicle.setDriver(userRepository.findById(2L).orElseThrow());
        vehicle.setPackageType(packageTypeRepository.findById(1L).orElseThrow());
        vehicle.setRegNo("GP 999-999");
        vehicle.setColor("Black");
        vehicle.setActive(true);
        vehicle.setVerified(false);
        var savedVehicle = vehicleRepository.saveAndFlush(vehicle);
        assertThat(savedVehicle.getId()).isGreaterThan(5L);
        assertThat(savedUser.getCreatedAt()).isNotNull();
        assertThat(savedUser.getUpdatedAt()).isNotNull();
    }

    private void assertModelMake(String modelName, String makeName) {
        var actualMake = jdbcTemplate.queryForObject(
                "SELECT mk.name FROM car_models cm JOIN car_makes mk ON mk.id = cm.car_make_id "
                        + "WHERE cm.name = ?",
                String.class,
                modelName
        );
        assertThat(actualMake).isEqualTo(makeName);
    }
}
