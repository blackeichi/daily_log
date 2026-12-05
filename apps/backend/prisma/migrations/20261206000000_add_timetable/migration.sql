CREATE TABLE "Timetable" (
  "id" SERIAL NOT NULL,
  "userId" INTEGER NOT NULL,
  "entries" JSONB NOT NULL DEFAULT '[]',
  "revision" INTEGER NOT NULL DEFAULT 1,
  "updatedAt" TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT "Timetable_pkey" PRIMARY KEY ("id")
);
CREATE UNIQUE INDEX "Timetable_userId_key" ON "Timetable"("userId");
ALTER TABLE "Timetable" ADD CONSTRAINT "Timetable_userId_fkey" FOREIGN KEY ("userId") REFERENCES "User"("id") ON DELETE CASCADE ON UPDATE CASCADE;
