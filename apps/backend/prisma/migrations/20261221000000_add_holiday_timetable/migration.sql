-- Existing entries remain the weekday timetable.
ALTER TABLE "Timetable"
  ADD COLUMN "holidayEntries" JSONB NOT NULL DEFAULT '[]',
  ADD COLUMN "holidayOverrides" JSONB NOT NULL DEFAULT '[]';
