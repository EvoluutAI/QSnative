-- Anguillan / Caribbean restaurant sample menu
-- Prices in XCD cents. No tax (Anguilla has no VAT/GST).

-- Categories ---------------------------------------------------------------
INSERT INTO categories (id, name, sort_order, active) VALUES
  (1, 'Starters',  1, 1),
  (2, 'Mains',     2, 1),
  (3, 'Sides',     3, 1),
  (4, 'Desserts',  4, 1),
  (5, 'Drinks',    5, 1),
  (6, 'Beer & Wine', 6, 1),
  (7, 'Cocktails', 7, 1)
ON DUPLICATE KEY UPDATE name=VALUES(name), sort_order=VALUES(sort_order), active=VALUES(active);

-- Items --------------------------------------------------------------------
-- price_cents in XCD cents (e.g. 2400 = $24.00 XCD)
-- tax_rate_id = 1 (No Tax) for all
-- quick_add = 1 for top-sellers shown on tile grid

INSERT INTO items (sku, barcode, name, price_cents, tax_rate_id, category_id, quick_add, sort_order, active) VALUES
  -- Starters
  ('ST-CONCH', NULL, 'Conch Fritters',          2400, 1, 1, 1,  1, 1),
  ('ST-SFC',   NULL, 'Saltfish Cakes',          1800, 1, 1, 0,  2, 1),
  ('ST-CSAL',  NULL, 'Caesar Salad',            1600, 1, 1, 0,  3, 1),
  ('ST-GBRD',  NULL, 'Garlic Bread',             900, 1, 1, 0,  4, 1),
  ('ST-SOUP',  NULL, 'Soup of the Day',         1400, 1, 1, 0,  5, 1),
  ('ST-CWING', NULL, 'Jerk Chicken Wings',      1900, 1, 1, 1,  6, 1),

  -- Mains
  ('MN-MAHI',  NULL, 'Grilled Mahi Mahi',       4800, 1, 2, 1,  1, 1),
  ('MN-LOBS',  NULL, 'Caribbean Lobster (seasonal)', 9500, 1, 2, 0, 2, 1),
  ('MN-JERK',  NULL, 'Jerk Chicken',            3800, 1, 2, 1,  3, 1),
  ('MN-RIBS',  NULL, 'BBQ Pork Ribs',           4200, 1, 2, 1,  4, 1),
  ('MN-SNAP',  NULL, 'Grilled Red Snapper',     5200, 1, 2, 0,  5, 1),
  ('MN-GOAT',  NULL, 'Curry Goat',              3600, 1, 2, 0,  6, 1),
  ('MN-BURG',  NULL, 'Beach Burger & Fries',    3200, 1, 2, 1,  7, 1),
  ('MN-FISH',  NULL, 'Fish & Chips',            3000, 1, 2, 1,  8, 1),
  ('MN-PAST',  NULL, 'Veggie Pasta',            2800, 1, 2, 0,  9, 1),
  ('MN-STEK',  NULL, 'Ribeye Steak',            6800, 1, 2, 0, 10, 1),

  -- Sides
  ('SD-RICE',  NULL, 'Rice & Peas',              900, 1, 3, 0,  1, 1),
  ('SD-FRY',   NULL, 'Fries',                    700, 1, 3, 1,  2, 1),
  ('SD-PLAN',  NULL, 'Fried Plantains',          800, 1, 3, 0,  3, 1),
  ('SD-SLAW',  NULL, 'Coleslaw',                 600, 1, 3, 0,  4, 1),
  ('SD-VEG',   NULL, 'Steamed Vegetables',       800, 1, 3, 0,  5, 1),
  ('SD-MAC',   NULL, 'Mac & Cheese',             900, 1, 3, 0,  6, 1),

  -- Desserts
  ('DS-COCT',  NULL, 'Coconut Tart',            1200, 1, 4, 0,  1, 1),
  ('DS-CHOC',  NULL, 'Chocolate Lava Cake',     1400, 1, 4, 1,  2, 1),
  ('DS-ICE',   NULL, 'Ice Cream (3 scoops)',     900, 1, 4, 0,  3, 1),
  ('DS-KEY',   NULL, 'Key Lime Pie',            1200, 1, 4, 0,  4, 1),

  -- Drinks (non-alcoholic)
  ('DR-WAT',   NULL, 'Bottled Water',            400, 1, 5, 1,  1, 1),
  ('DR-SOD',   NULL, 'Soft Drink',               500, 1, 5, 1,  2, 1),
  ('DR-JUI',   NULL, 'Fresh Juice',              700, 1, 5, 0,  3, 1),
  ('DR-COF',   NULL, 'Coffee',                   500, 1, 5, 0,  4, 1),
  ('DR-TEA',   NULL, 'Tea',                      400, 1, 5, 0,  5, 1),
  ('DR-LMN',   NULL, 'Fresh Lemonade',           600, 1, 5, 0,  6, 1),

  -- Beer & Wine
  ('BR-CARB',  NULL, 'Carib Beer',              1000, 1, 6, 1,  1, 1),
  ('BR-HEIN',  NULL, 'Heineken',                1100, 1, 6, 0,  2, 1),
  ('BR-CORN',  NULL, 'Corona',                  1100, 1, 6, 0,  3, 1),
  ('BR-WGLR',  NULL, 'House White Wine (glass)',1400, 1, 6, 0,  4, 1),
  ('BR-RGLR',  NULL, 'House Red Wine (glass)',  1400, 1, 6, 0,  5, 1),
  ('BR-WBTL',  NULL, 'House White Wine (bottle)',5800, 1, 6, 0,  6, 1),
  ('BR-RBTL',  NULL, 'House Red Wine (bottle)', 5800, 1, 6, 0,  7, 1),

  -- Cocktails
  ('CK-RUMP',  NULL, 'Rum Punch',               1500, 1, 7, 1,  1, 1),
  ('CK-PCOL',  NULL, 'Pina Colada',             1600, 1, 7, 1,  2, 1),
  ('CK-MOJI',  NULL, 'Mojito',                  1500, 1, 7, 0,  3, 1),
  ('CK-DAIQ',  NULL, 'Strawberry Daiquiri',     1500, 1, 7, 0,  4, 1),
  ('CK-MART',  NULL, 'Martini',                 1700, 1, 7, 0,  5, 1)
ON DUPLICATE KEY UPDATE
  name=VALUES(name),
  price_cents=VALUES(price_cents),
  category_id=VALUES(category_id),
  quick_add=VALUES(quick_add),
  sort_order=VALUES(sort_order),
  active=VALUES(active);

-- Modifier groups & options ------------------------------------------------
INSERT INTO modifier_groups (id, name, required, min_select, max_select) VALUES
  (1, 'Cooking Temp', 1, 1, 1),
  (2, 'Burger Add-ons', 0, 0, 5),
  (3, 'Side Choice', 1, 1, 1)
ON DUPLICATE KEY UPDATE name=VALUES(name), required=VALUES(required), min_select=VALUES(min_select), max_select=VALUES(max_select);

INSERT INTO modifier_options (id, group_id, name, price_delta_cents, sort_order, active) VALUES
  (1, 1, 'Rare',         0, 1, 1),
  (2, 1, 'Medium Rare',  0, 2, 1),
  (3, 1, 'Medium',       0, 3, 1),
  (4, 1, 'Medium Well',  0, 4, 1),
  (5, 1, 'Well Done',    0, 5, 1),
  (6, 2, 'Extra Cheese', 200, 1, 1),
  (7, 2, 'Bacon',        300, 2, 1),
  (8, 2, 'Avocado',      250, 3, 1),
  (9, 2, 'Fried Egg',    200, 4, 1),
  (10, 3, 'Fries',         0, 1, 1),
  (11, 3, 'Rice & Peas',   0, 2, 1),
  (12, 3, 'Salad',         0, 3, 1),
  (13, 3, 'Plantains',   100, 4, 1)
ON DUPLICATE KEY UPDATE
  name=VALUES(name), price_delta_cents=VALUES(price_delta_cents),
  sort_order=VALUES(sort_order), active=VALUES(active);

-- Link modifier groups to items
INSERT INTO item_modifier_groups (item_id, group_id, sort_order)
SELECT i.id, 1, 1 FROM items i WHERE i.sku IN ('MN-STEK','MN-BURG')
ON DUPLICATE KEY UPDATE sort_order=VALUES(sort_order);

INSERT INTO item_modifier_groups (item_id, group_id, sort_order)
SELECT i.id, 2, 2 FROM items i WHERE i.sku = 'MN-BURG'
ON DUPLICATE KEY UPDATE sort_order=VALUES(sort_order);

INSERT INTO item_modifier_groups (item_id, group_id, sort_order)
SELECT i.id, 3, 3 FROM items i WHERE i.sku IN ('MN-BURG','MN-STEK','MN-JERK','MN-RIBS','MN-MAHI','MN-SNAP','MN-FISH')
ON DUPLICATE KEY UPDATE sort_order=VALUES(sort_order);
