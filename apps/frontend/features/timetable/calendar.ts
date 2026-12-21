export type DayType = "weekday" | "holiday";

export function localDateKey(date: Date) {
  return [date.getFullYear(), String(date.getMonth() + 1).padStart(2, "0"), String(date.getDate()).padStart(2, "0")].join("-");
}

export function getDayType(date: Date, holidayDates: readonly string[], overrides: readonly string[]): DayType {
  const key = localDateKey(date);
  return date.getDay() === 0 || date.getDay() === 6 || holidayDates.includes(key) || overrides.includes(key)
    ? "holiday" : "weekday";
}
