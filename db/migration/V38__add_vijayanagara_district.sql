-- Karnataka split Vijayanagara off from Ballari in 2021; config.district was
-- never updated for it (confirmed empirically - only 31 districts, no
-- Vijayanagara row). The "144 Talukas and 39 District list.xlsx" master
-- data update treats Vijayanagara as its own district with 4 taluka NRCs
-- (Kudligi/Harapanahalli/Hagaribommanahalli/Hadagali), so those 4 taluka
-- rows move out of Ballari to the new district. Idempotent: safe to re-run.

IF NOT EXISTS (SELECT 1 FROM config.district WHERE district_name = 'Vijayanagara')
BEGIN
    INSERT INTO config.district (district_name, created_on) VALUES ('Vijayanagara', GETDATE());
END
GO

UPDATE t
SET t.district_id = (SELECT district_id FROM config.district WHERE district_name = 'Vijayanagara')
FROM config.taluka t
WHERE t.taluka_name IN ('Kudligi', 'Harapanahalli', 'Hagaribommanahalli', 'Hadagali')
  AND t.district_id = (SELECT district_id FROM config.district WHERE district_name = 'Ballari');
GO
