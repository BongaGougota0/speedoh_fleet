-- South African demo operational data.
-- All demo users share the BCrypt hash of "Speedoh@123".

-- Users
INSERT INTO users (id, code, name, email, phone, country_code, commission, email_verified_at, password, is_active, is_online, creator_id, language, remember_token, created_at, updated_at, deleted_at) VALUES
(1, 'ADM0001', 'Admin Account', 'admin@speedoh.co.za', '+27115550100', '+27', '0.00', '2026-01-10 09:00:00', '$2a$10$RVv8ZE5xIVHJ5YhveIHc9.6tkP7tkNlfZjUmYgpMepcr7Y.CR1Mjq', true, false, NULL, 'en', NULL, '2026-01-10 08:00:00', '2026-01-10 08:00:00', NULL),
(2, 'DRV0001', 'Thabo Mokoena', 'thabo.mokoena@speedoh.co.za', '+27821234501', '+27', '10.00', '2026-01-10 09:00:00', '$2a$10$RVv8ZE5xIVHJ5YhveIHc9.6tkP7tkNlfZjUmYgpMepcr7Y.CR1Mjq', true, false, NULL, 'en', NULL, '2026-01-10 08:00:00', '2026-01-10 08:00:00', NULL),
(3, 'DRV0002', 'Pieter van der Merwe', 'pieter.vandermerwe@speedoh.co.za', '+27821234502', '+27', '12.50', '2026-01-10 09:00:00', '$2a$10$RVv8ZE5xIVHJ5YhveIHc9.6tkP7tkNlfZjUmYgpMepcr7Y.CR1Mjq', true, false, NULL, 'en', NULL, '2026-01-10 08:00:00', '2026-01-10 08:00:00', NULL),
(4, 'DRV0003', 'Lerato Dlamini', 'lerato.dlamini@speedoh.co.za', '+27821234503', '+27', '15.00', '2026-01-10 09:00:00', '$2a$10$RVv8ZE5xIVHJ5YhveIHc9.6tkP7tkNlfZjUmYgpMepcr7Y.CR1Mjq', true, false, NULL, 'en', NULL, '2026-01-10 08:00:00', '2026-01-10 08:00:00', NULL),
(5, 'CUS0001', 'Naledi Khumalo', 'naledi.khumalo@example.co.za', '+27831234504', '+27', '0.00', '2026-01-10 09:00:00', '$2a$10$RVv8ZE5xIVHJ5YhveIHc9.6tkP7tkNlfZjUmYgpMepcr7Y.CR1Mjq', true, false, NULL, 'en', NULL, '2026-01-10 08:00:00', '2026-01-10 08:00:00', NULL),
(6, 'CUS0002', 'James Naidoo', 'james.naidoo@example.co.za', '+27831234505', '+27', '0.00', '2026-01-10 09:00:00', '$2a$10$RVv8ZE5xIVHJ5YhveIHc9.6tkP7tkNlfZjUmYgpMepcr7Y.CR1Mjq', true, false, NULL, 'en', NULL, '2026-01-10 08:00:00', '2026-01-10 08:00:00', NULL);
SELECT setval(pg_get_serial_sequence('users', 'id'), (SELECT MAX(id) FROM users));

-- Role assignments
INSERT INTO model_has_roles (role_id, model_type, model_id) VALUES
(1, 'App\Models\User', 1),
(2, 'App\Models\User', 2),
(2, 'App\Models\User', 3),
(2, 'App\Models\User', 4),
(3, 'App\Models\User', 5),
(3, 'App\Models\User', 6);

-- Fleets
INSERT INTO fleets (id, name, phone, email, address, created_at, updated_at) VALUES
(1, 'Jozi Freight Solutions', '+27115550111', 'ops@jozifreight.co.za', '12 Main Reef Road, Johannesburg, Gauteng, 2001', '2026-01-12 09:00:00', '2026-01-12 09:00:00'),
(2, 'Cape Route Logistics', '+27215550112', 'logistics@caperoute.co.za', '45 Voortrekker Road, Bellville, Cape Town, Western Cape, 7530', '2026-01-12 09:00:00', '2026-01-12 09:00:00');
SELECT setval(pg_get_serial_sequence('fleets', 'id'), (SELECT MAX(id) FROM fleets));

-- Fleet users
INSERT INTO fleet_user (fleet_id, user_id) VALUES
(1, 1),
(1, 2),
(1, 3),
(2, 1),
(2, 4);

-- Vehicles
INSERT INTO vehicles (id, car_model_id, driver_id, package_type_id, reg_no, color, is_active, verified, created_at, updated_at) VALUES
(1, 1, 2, 4, 'CA 123-456', 'White', true, true, '2026-01-15 10:00:00', '2026-01-15 10:00:00'),
(2, 10, 3, 2, 'CY 456-789', 'Silver', true, true, '2026-01-15 10:00:00', '2026-01-15 10:00:00'),
(3, 16, 4, 5, 'BC 12 XY GP', 'Blue', true, false, '2026-01-15 10:00:00', '2026-01-15 10:00:00'),
(4, 26, 2, 1, 'HN 45 KL GP', 'Black', false, true, '2026-01-15 10:00:00', '2026-01-15 10:00:00'),
(5, 22, 3, NULL, 'ND 123-456', 'Red', true, false, '2026-01-15 10:00:00', '2026-01-15 10:00:00');
SELECT setval(pg_get_serial_sequence('vehicles', 'id'), (SELECT MAX(id) FROM vehicles));

-- Fleet vehicles
INSERT INTO fleet_vehicle (fleet_id, vehicle_id) VALUES
(1, 3),
(1, 4),
(2, 1),
(2, 2),
(2, 5);

-- Delivery addresses
INSERT INTO delivery_addresses (id, name, description, address, latitude, longitude, city, state, country, is_default, user_id, created_at, updated_at) VALUES
(1, 'Naledi Khumalo Home', NULL, '27 Bree Street, Johannesburg, Gauteng, 2001', '-26.2041', '28.0473', 'Johannesburg', 'Gauteng', 'South Africa', true, 5, '2026-01-20 08:00:00', '2026-01-20 08:00:00'),
(2, 'Johannesburg Warehouse', 'Pickup depot', '12 Main Reef Road, Johannesburg, Gauteng, 2001', '-26.2100', '28.0400', 'Johannesburg', 'Gauteng', 'South Africa', false, 5, '2026-01-20 08:00:00', '2026-01-20 08:00:00'),
(3, 'James Naidoo Home', NULL, '45 Florida Road, Durban, KwaZulu-Natal, 4001', '-29.8587', '31.0218', 'Durban', 'KwaZulu-Natal', 'South Africa', true, 6, '2026-01-20 08:00:00', '2026-01-20 08:00:00'),
(4, 'Durban Depot', 'Pickup depot', '10 Umgeni Road, Durban, KwaZulu-Natal, 4001', '-29.8500', '31.0300', 'Durban', 'KwaZulu-Natal', 'South Africa', false, 6, '2026-01-20 08:00:00', '2026-01-20 08:00:00'),
(5, 'Pretoria Office', NULL, '120 Church Street, Pretoria, Gauteng, 0002', '-25.7479', '28.2293', 'Pretoria', 'Gauteng', 'South Africa', false, 5, '2026-01-20 08:00:00', '2026-01-20 08:00:00'),
(6, 'Cape Town Residence', NULL, '18 Long Street, Cape Town, Western Cape, 8001', '-33.9249', '18.4241', 'Cape Town', 'Western Cape', 'South Africa', false, 6, '2026-01-20 08:00:00', '2026-01-20 08:00:00'),
(7, 'Gqeberha Office', NULL, '5 Govan Mbeki Avenue, Gqeberha, Eastern Cape, 6001', '-33.9608', '25.6022', 'Gqeberha', 'Eastern Cape', 'South Africa', false, 6, '2026-01-20 08:00:00', '2026-01-20 08:00:00'),
(8, 'Bloemfontein Home', NULL, '22 Church Street, Bloemfontein, Free State, 9301', '-29.0852', '26.1596', 'Bloemfontein', 'Free State', 'South Africa', false, 5, '2026-01-20 08:00:00', '2026-01-20 08:00:00');
SELECT setval(pg_get_serial_sequence('delivery_addresses', 'id'), (SELECT MAX(id) FROM delivery_addresses));

-- Orders
INSERT INTO orders (id, code, verification_code, note, reason, payment_status, sub_total, discount, delivery_fee, commission, total, pickup_date, pickup_time, delivery_date, delivery_time, package_type_id, weight, width, length, height, payer, payment_method_id, user_id, driver_id, created_at, updated_at, deleted_at) VALUES
(1, 'SH0001', '482910', 'Handle with care', NULL, 'successful', '250.00', '0.00', '45.00', '44.25', '295.00', '2026-02-02', '09:00:00', '2026-02-02', '13:30:00', 2, '5.50', '30.00', '40.00', '20.00', true, 2, 5, 2, '2026-02-01 08:00:00', '2026-02-01 08:00:00', NULL),
(2, 'SH0002', '731205', NULL, NULL, 'pending', '450.00', '50.00', '70.00', '70.50', '470.00', '2026-02-10', '10:00:00', '2026-02-10', '16:00:00', 3, '12.00', '60.00', '50.00', '45.00', true, 1, 6, 3, '2026-02-08 09:00:00', '2026-02-08 09:00:00', NULL),
(3, 'SH0003', '905318', 'Fragile furniture', NULL, 'review', '800.00', '0.00', '120.00', '138.00', '920.00', '2026-03-05', '08:30:00', '2026-03-05', '17:00:00', 4, '35.00', '200.00', '90.00', '85.00', true, 5, 5, 4, '2026-03-03 07:00:00', '2026-03-03 07:00:00', NULL),
(4, 'SH0004', '118274', NULL, 'Customer payment failed', 'failed', '150.00', '0.00', '45.00', '29.25', '195.00', '2026-03-18', '11:00:00', '2026-03-18', '15:00:00', 1, '1.00', '35.00', '25.00', '5.00', true, 3, 6, NULL, '2026-03-17 10:00:00', '2026-03-17 10:00:00', NULL),
(5, 'SH0005', '640923', 'Bulk stock shipment', NULL, 'successful', '1200.00', '100.00', '250.00', '202.50', '1350.00', '2026-04-01', '07:00:00', '2026-04-01', '18:00:00', 5, '120.00', '120.00', '100.00', '110.00', true, 4, 5, 3, '2026-03-30 12:00:00', '2026-03-30 12:00:00', NULL);
SELECT setval(pg_get_serial_sequence('orders', 'id'), (SELECT MAX(id) FROM orders));

-- Order stops
INSERT INTO order_stops (id, is_first, price, order_id, stop_id, name, phone, note, verified, created_at, updated_at, deleted_at) VALUES
(1, true, '0.00', 1, 1, 'Naledi Khumalo', '+27831234504', 'Pickup from sender', true, '2026-02-01 08:00:00', '2026-02-01 08:00:00', NULL),
(2, false, '0.00', 1, 3, 'James Naidoo', '+27831234505', 'Call on arrival', false, '2026-02-01 08:00:00', '2026-02-01 08:00:00', NULL),
(3, true, '0.00', 2, 3, 'James Naidoo', '+27831234505', 'Pickup from sender', true, '2026-02-08 09:00:00', '2026-02-08 09:00:00', NULL),
(4, false, '0.00', 2, 5, 'Naledi Khumalo', '+27831234504', 'Deliver to office', false, '2026-02-08 09:00:00', '2026-02-08 09:00:00', NULL),
(5, true, '0.00', 3, 2, 'Sipho Mahlangu', '+27115550121', 'Warehouse collection', true, '2026-03-03 07:00:00', '2026-03-03 07:00:00', NULL),
(6, false, '0.00', 3, 6, 'Naledi Khumalo', '+27831234504', 'Call on arrival', false, '2026-03-03 07:00:00', '2026-03-03 07:00:00', NULL),
(7, true, '0.00', 4, 4, 'Ayesha Patel', '+27315550122', 'Depot collection', true, '2026-03-17 10:00:00', '2026-03-17 10:00:00', NULL),
(8, false, '0.00', 4, 7, 'James Naidoo', '+27831234505', 'Deliver to office', false, '2026-03-17 10:00:00', '2026-03-17 10:00:00', NULL),
(9, true, '0.00', 5, 2, 'Sipho Mahlangu', '+27115550121', 'Warehouse collection', true, '2026-03-30 12:00:00', '2026-03-30 12:00:00', NULL),
(10, false, '0.00', 5, 8, 'Naledi Khumalo', '+27831234504', 'Call on arrival', false, '2026-03-30 12:00:00', '2026-03-30 12:00:00', NULL);
SELECT setval(pg_get_serial_sequence('order_stops', 'id'), (SELECT MAX(id) FROM order_stops));

-- Payments
INSERT INTO payments (id, amount, ref, session_id, order_id, status, created_at, updated_at) VALUES
(1, '295.00', 'PF-SH0001', 'pf_sess_sh0001', 1, 'successful', '2026-02-01 08:00:00', '2026-02-01 08:00:00'),
(2, '470.00', NULL, NULL, 2, 'pending', '2026-02-08 09:00:00', '2026-02-08 09:00:00'),
(3, '920.00', 'YOCO-SH0003', 'yoco_sess_sh0003', 3, 'review', '2026-03-03 07:00:00', '2026-03-03 07:00:00'),
(4, '195.00', 'OZOW-SH0004', 'ozow_sess_sh0004', 4, 'failed', '2026-03-17 10:00:00', '2026-03-17 10:00:00'),
(5, '1350.00', 'EFT-SH0005', NULL, 5, 'successful', '2026-03-30 12:00:00', '2026-03-30 12:00:00');
SELECT setval(pg_get_serial_sequence('payments', 'id'), (SELECT MAX(id) FROM payments));

-- Commissions
INSERT INTO commissions (id, order_id, admin_commission, driver_commission, created_at, updated_at) VALUES
(1, 1, '26.55', '17.70', '2026-02-01 08:00:00', '2026-02-01 08:00:00'),
(2, 2, '42.30', '28.20', '2026-02-08 09:00:00', '2026-02-08 09:00:00'),
(3, 3, '82.80', '55.20', '2026-03-03 07:00:00', '2026-03-03 07:00:00'),
(4, 4, '29.25', '0.00', '2026-03-17 10:00:00', '2026-03-17 10:00:00'),
(5, 5, '121.50', '81.00', '2026-03-30 12:00:00', '2026-03-30 12:00:00');
SELECT setval(pg_get_serial_sequence('commissions', 'id'), (SELECT MAX(id) FROM commissions));
