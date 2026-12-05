import type { Metadata } from "next";
import TimetableUI from "@/features/timetable/TimetableUI";

export const metadata: Metadata = { title: "시간표" };

export default function TimetablePage() {
  return <TimetableUI />;
}
