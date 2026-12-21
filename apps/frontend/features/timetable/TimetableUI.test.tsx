import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import TimetableUI from "./TimetableUI";
import { apiClient } from "@/lib/api/client";

jest.mock("@/lib/api/client", () => ({ apiClient: jest.fn() }));
const api = apiClient as jest.Mock;
const base = {
  entries: [{ id: "work", title: "업무", start: "09:00", end: "10:00", color: "#64748b", notify: true }],
  holidayEntries: [], holidayOverrides: [],
  holidayDates: ["2026-12-25"], holidayYears: [2026], revision: 3, updatedAt: null,
};

beforeEach(() => api.mockReset());

it("keeps weekday edits while switching tabs and saves both templates and manual holidays", async () => {
  api.mockResolvedValueOnce(base).mockImplementationOnce(async (_path, options) => ({
    ...base, ...options.body, revision: 4,
  }));
  render(<TimetableUI />);
  fireEvent.click(await screen.findByRole("button", { name: "평일", exact: true }));
  fireEvent.change(screen.getByLabelText("업무 이름"), { target: { value: "공부" } });
  fireEvent.change(screen.getByLabelText("시작", { exact: true }), { target: { value: "11:00" } });
  fireEvent.change(screen.getByLabelText("종료", { exact: false, selector: "input[type=time]" }), { target: { value: "12:00" } });
  fireEvent.click(screen.getByRole("button", { name: "업무 추가" }));
  fireEvent.click(screen.getByRole("button", { name: "휴일", exact: true }));
  expect(screen.queryByText("공부")).not.toBeInTheDocument();
  fireEvent.change(screen.getByLabelText("업무 이름"), { target: { value: "휴식" } });
  fireEvent.click(screen.getByRole("button", { name: "업무 추가" }));
  fireEvent.change(screen.getByLabelText("직접 지정할 휴일 날짜"), { target: { value: "2026-12-28" } });
  fireEvent.click(screen.getByRole("button", { name: "추가", exact: true }));
  fireEvent.click(screen.getByRole("button", { name: "시간표 저장" }));
  await waitFor(() => expect(api).toHaveBeenCalledTimes(2));
  const body = api.mock.calls[1][1].body;
  expect(body.entries.map((e: {title: string}) => e.title)).toEqual(["업무", "공부"]);
  expect(body.holidayEntries.map((e: {title: string}) => e.title)).toEqual(["휴식"]);
  expect(body.holidayOverrides).toEqual(["2026-12-28"]);
  expect(body.expectedRevision).toBe(3);
});

it("does not offer an editor if the backend has not been upgraded", async () => {
  api.mockResolvedValueOnce({ entries: [], revision: 0, updatedAt: null });
  render(<TimetableUI />);
  expect(await screen.findByRole("alert")).toHaveTextContent("서버 업데이트");
  expect(screen.queryByRole("button", { name: "시간표 저장" })).not.toBeInTheDocument();
});
