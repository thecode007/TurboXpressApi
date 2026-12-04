-- ============================================================================
-- Translate Delivery Zone Names (Arabic name_ar -> English name)
-- Generated from exported delivery_zones table (112 Beirut / Mount Lebanon zones)
-- ============================================================================

BEGIN;

-- 1. Ensure the Arabic name column exists
ALTER TABLE delivery_zones
    ADD COLUMN IF NOT EXISTS name_ar VARCHAR(255);

-- 2. Clean leading/trailing whitespace on existing Arabic names
UPDATE delivery_zones
SET name_ar = BTRIM(name_ar)
WHERE name_ar IS NOT NULL
  AND name_ar <> BTRIM(name_ar);

-- 3. Update English `name` for all zones by ID
WITH translations (id, name_en) AS (
    VALUES
        (1, 'Mar Mitr'),
        (2, 'Ain El Mreisseh'),
        (3, 'Minet El Hosn'),
        (4, 'Hammam El Askari'),
        (5, 'Clemenceau'),
        (6, 'Koraytem'),
        (7, 'Snoubra'),
        (8, 'Sanayeh'),
        (9, 'Zarif'),
        (11, 'Raouche'),
        (12, 'Bachoura'),
        (13, 'Basta El Tahta'),
        (14, 'Basta El Fawka'),
        (15, 'Msaytbeh'),
        (16, 'Sassine Square'),
        (17, 'Shatila'),
        (18, 'Tallet El Druze'),
        (20, 'Tarik El Jdideh'),
        (21, 'Wata El Msaytbeh'),
        (22, 'Hamra'),
        (23, 'Dar El Fatwa'),
        (25, 'Zokak El Blat'),
        (26, 'Amiliyah'),
        (27, 'Ras El Nabeh'),
        (28, 'Zaitunay'),
        (30, 'Tallet El Khayat'),
        (32, 'Downtown'),
        (34, 'Burj Abi Haidar'),
        (35, 'Verdun'),
        (37, 'Manara'),
        (38, 'American University (AUB)'),
        (39, 'Bliss Street'),
        (40, 'Ras Beirut'),
        (41, 'Kfarchima'),
        (44, 'Bchamoun'),
        (45, 'Deir Koubel'),
        (46, 'Bsaba'),
        (47, 'Kobbet Choueifat'),
        (48, 'Ain Anoub'),
        (49, 'Houmal'),
        (50, 'Btachay'),
        (52, 'Aitat'),
        (53, 'Bleibel'),
        (55, 'Hadath'),
        (58, 'Sahraa Choueifat'),
        (60, 'Barakat'),
        (61, 'Choueifat'),
        (62, 'Kfarchima Bridge'),
        (63, 'Five Wings (Ajnihat El Khamsa)'),
        (64, 'University Campus (Hass El Jameaa)'),
        (65, 'Lebanese University'),
        (66, 'Hay El Sellom'),
        (67, 'Laylaki'),
        (68, 'Mreijeh'),
        (70, 'Tahwitet El Ghadir'),
        (72, 'Saint George'),
        (73, 'Kafaat'),
        (74, 'Mecanique'),
        (75, 'Jamous'),
        (76, 'Sainte Therese'),
        (77, 'Maamoura'),
        (78, 'Rweiss'),
        (79, 'Bir El Abed'),
        (80, 'Mcharrafieh'),
        (82, 'Beirut International Airport'),
        (83, 'Cocodi'),
        (85, 'Airport Road'),
        (86, 'Haret Hreik'),
        (87, 'Burj El Barajneh Camp'),
        (88, 'Burj El Barajneh'),
        (89, 'Bir Hassan'),
        (90, 'Sports City'),
        (92, 'Ghobeiry'),
        (94, 'Tayouneh'),
        (95, 'Jalloul'),
        (97, 'Jnah'),
        (98, 'Ouzai'),
        (99, 'Ouzai Highway'),
        (100, 'Hay El Abyad'),
        (101, 'Al Qaem Street'),
        (102, 'Sfeir'),
        (105, 'Hay Madi'),
        (106, 'Moawad'),
        (107, 'Mar Mikhael Church'),
        (108, 'Galerie Semaan'),
        (110, 'Hay El Amerikan'),
        (111, 'Chiyah'),
        (112, 'Ain El Remmaneh'),
        (113, 'Badaro'),
        (114, 'Adlieh'),
        (115, 'Mathaf (Museum)'),
        (116, 'Horsh Beirut'),
        (117, 'Hippodrome'),
        (118, 'Kahale'),
        (119, 'Karantina'),
        (120, 'Saifi'),
        (122, 'Saint George Hospital (Roum)'),
        (123, 'Geitawi'),
        (124, 'Gemmayzeh'),
        (125, 'Mar Mikhael'),
        (126, 'Dora'),
        (128, 'Mazraa'),
        (129, 'Mar Elias'),
        (130, 'UNESCO'),
        (131, 'Ramlet El Bayda'),
        (132, 'Cola'),
        (133, 'Furn El Chebbak'),
        (134, 'Achrafieh'),
        (135, 'Bourj Hammoud'),
        (136, 'Sin El Fil'),
        (137, 'Dekwaneh'),
        (138, 'Baabda')
)
UPDATE delivery_zones dz
SET name = t.name_en
FROM translations t
WHERE dz.id = t.id;

COMMIT;

-- 4. Verify all zones now have English `name` and Arabic `name_ar`
SELECT id, name, name_ar, is_active
FROM delivery_zones
ORDER BY id;
