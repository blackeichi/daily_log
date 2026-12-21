import { getDayType, localDateKey } from "./calendar";

describe("timetable day selection", () => {
  const date = (day: number) => new Date(2026, 11, day, 13, 0);
  it("distinguishes weekdays, weekends, public holidays and manual holidays", () => {
    expect(getDayType(date(21), [], [])).toBe("weekday");
    expect(getDayType(date(25), ["2026-12-25"], [])).toBe("holiday");
    expect(getDayType(date(26), [], [])).toBe("holiday");
    expect(getDayType(date(27), [], [])).toBe("holiday");
    expect(getDayType(date(28), [], ["2026-12-28"])).toBe("holiday");
  });
  it("uses the local calendar date and changes at midnight", () => {
    expect(localDateKey(new Date(2027, 0, 1, 0, 0))).toBe("2027-01-01");
    expect(getDayType(new Date(2026, 11, 24, 23, 59), ["2026-12-25"], [])).toBe("weekday");
    expect(getDayType(new Date(2026, 11, 25, 0, 0), ["2026-12-25"], [])).toBe("holiday");
  });
});
