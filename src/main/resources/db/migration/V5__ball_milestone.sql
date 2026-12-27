-- V5: milestone alert raised by a ball (fifty / century / three-wicket haul / five-wicket haul).
-- Nullable: balls without a milestone keep NULL; old rows are unaffected.

ALTER TABLE balls ADD COLUMN milestone VARCHAR(160);
