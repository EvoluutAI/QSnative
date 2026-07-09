-- Default staff users for development.
-- PINs are bcrypt-hashed. Change before any real deployment.
--   Cashier  PIN: 1234
--   Manager  PIN: 5678
--   Admin    PIN: 9999

INSERT INTO users (id, name, pin_hash, role, active) VALUES
  (1, 'Cashier', '$2y$10$M7udrhfkAzzPk2DF5mK34eZuauUZamQ2AFn/SNKmbkWq//mX/wAGK', 'cashier', 1),
  (2, 'Manager', '$2y$10$/TXEKx.XRn5KVbgjWiRSX.qYBIwMDBwilIfZnfOtJ/2njinDsoL6a', 'manager', 1),
  (3, 'Admin',   '$2y$10$rMOE5CidADZMnJWcfSVi6OkIipO4j5fcgE3v5kAY0Whpwude32.9W', 'admin',   1)
ON DUPLICATE KEY UPDATE name=VALUES(name), role=VALUES(role), active=VALUES(active);
