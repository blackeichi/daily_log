"use client";

import { useEffect, useMemo, useState, useRef } from "react";
import { apiClient } from "@/lib/api/client";
import { getDayType, localDateKey, type DayType } from "./calendar";

type Entry = { id: string; title: string; start: string; end: string; color: string; notify: boolean };
type Snapshot = {
  entries: Entry[]; holidayEntries: Entry[]; holidayOverrides: string[];
  holidayDates: string[]; holidayYears: number[];
  revision: number; updatedAt: string | null;
};
const COLORS = ["#64748b", "#f59e0b", "#38bdf8", "#34d399", "#a78bfa", "#fb7185", "#f97316", "#2dd4bf", "#818cf8"] as const;
const toMinute = (time: string): number => {
  if (!/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(time) && time !== "24:00") return Number.NaN;
  return Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5));
};
const formatMinutes = (min: number) => `${Math.floor(min / 60)}시간 ${min % 60}분`;
const EMPTY: Snapshot = { entries: [], holidayEntries: [], holidayOverrides: [], holidayDates: [], holidayYears: [], revision: 0, updatedAt: null };
const DEFAULT_FORM: Omit<Entry, "id"> = { title: "", start: "09:00", end: "10:00", color: COLORS[2], notify: true };
const sorted = (items: Entry[]) => [...items].sort((a,b) => toMinute(a.start) - toMinute(b.start));
const fingerprint = (items: Entry[]) => JSON.stringify(sorted(items).map(({ id, title, start, end, color, notify }) => [id, title, start, end, color, notify]));
function requireHolidaySnapshot(result: Snapshot) {
  if (![result.entries, result.holidayEntries, result.holidayOverrides, result.holidayDates, result.holidayYears].every(Array.isArray)) {
    throw new Error("휴일 시간표를 사용하려면 서버 업데이트가 필요합니다.");
  }
  return result;
}
const uuid = () => typeof crypto !== "undefined" && "randomUUID" in crypto ? crypto.randomUUID() : `time_${Date.now()}_${Math.random().toString(36).slice(2)}`;

export default function TimetableUI() {
  const [snapshot, setSnapshot] = useState<Snapshot>(EMPTY);
  const [drafts, setDrafts] = useState<Record<DayType, Entry[]>>({ weekday: [], holiday: [] });
  const [overrides, setOverrides] = useState<string[]>([]);
  const [overrideDate, setOverrideDate] = useState("");
  const [selected, setSelected] = useState<DayType | null>(null);
  const [loading, setLoading] = useState(true);
  const [loaded, setLoaded] = useState(false);
  const editorRef = useRef<HTMLElement>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  const [editing, setEditing] = useState<string | null>(null);
  const [form, setForm] = useState<Omit<Entry, "id">>({ title: "", start: "09:00", end: "10:00", color: COLORS[2], notify: true });
  const [clock, setClock] = useState<Date | null>(null);
  const now = clock ? clock.getHours() * 60 + clock.getMinutes() : null;
  const todayType = clock ? getDayType(clock, snapshot.holidayDates, snapshot.holidayOverrides) : "weekday";
  const dayType = selected ?? todayType;
  const dayLabel = dayType === "weekday" ? "평일" : "휴일";
  const draft = drafts[dayType];
  const setDraft = (update: (old: Entry[]) => Entry[]) => setDrafts(old => ({ ...old, [dayType]: update(old[dayType]) }));

  const load = async () => {
    setLoading(true);
    try {
      const result = requireHolidaySnapshot(await apiClient<Snapshot>("/timetable", { cache: "no-store" }));
      setSnapshot(result); setDrafts({ weekday: result.entries, holiday: result.holidayEntries }); setOverrides(result.holidayOverrides); setSelected(null); setOverrideDate(""); setLoaded(true); setEditing(null); setForm({ title: "", start: "09:00", end: "10:00", color: COLORS[2], notify: true }); setError(""); setMessage("");
    } catch (e) { setError(e instanceof Error ? e.message : "시간표를 불러오지 못했습니다."); }
    finally { setLoading(false); }
  };

  useEffect(() => { void load(); }, []);
  useEffect(() => {
    const tick = () => setClock(new Date());
    tick(); const timer = setInterval(tick, 10_000); return () => clearInterval(timer);
  }, []);
  const entries = useMemo(() => sorted(draft), [draft]);
  const segments = useMemo(() => {
    const result: { start: number; end: number; color: string; title: string }[] = [];
    let cursor = 0;
    for (const e of entries) {
      const start = toMinute(e.start), end = toMinute(e.end);
      if (start > cursor) result.push({ start: cursor, end: start, color: "#e7e5e4", title: "미지정" });
      result.push({ start, end, color: e.color, title: e.title }); cursor = end;
    }
    if (cursor < 1440) result.push({ start: cursor, end: 1440, color: "#e7e5e4", title: "미지정" });
    return result;
  }, [entries]);
  const gradient = `conic-gradient(${segments.map(s => `${s.color} ${s.start / 1440 * 100}% ${s.end / 1440 * 100}%`).join(", ")})`;
  const used = entries.reduce((acc, entry) => acc + toMinute(entry.end) - toMinute(entry.start), 0);
  const current = entries.find(e => dayType === todayType && now !== null && toMinute(e.start) <= now && now < toMinute(e.end));
  const valid = (item: Omit<Entry, "id">) => Boolean(item.title.trim()) && item.title.trim().length <= 80 && /^([01]\d|2[0-3]):[0-5]\d$/.test(item.start) && (item.end === "24:00" || /^([01]\d|2[0-3]):[0-5]\d$/.test(item.end)) && (editing !== null || entries.length < 48) && toMinute(item.start) < toMinute(item.end) && entries.every(e => e.id === editing || toMinute(item.end) <= toMinute(e.start) || toMinute(item.start) >= toMinute(e.end));
  const dirty = fingerprint(drafts.weekday) !== fingerprint(snapshot.entries)
    || fingerprint(drafts.holiday) !== fingerprint(snapshot.holidayEntries)
    || JSON.stringify(overrides) !== JSON.stringify(snapshot.holidayOverrides);
  const selectDay = (type: DayType) => {
    if (dayType === type) return;
    if ((editing !== null || form.title.trim()) && !window.confirm("입력 중인 업무를 취소하고 시간표를 변경할까요?")) return;
    setEditing(null); setForm(DEFAULT_FORM); setSelected(type); setError(""); setMessage("");
  };
  const addOverride = () => {
    if (!overrideDate || overrides.includes(overrideDate) || overrides.length >= 366) return;
    setOverrides(old => [...old, overrideDate].sort()); setOverrideDate("");
    setMessage("직접 지정한 휴일을 서버에 저장해 주세요.");
  };

  const saveItem = () => {
    setSelected(dayType);
    if (!valid(form)) { setError("업무명(80자 이하), 시작·종료 시간, 다른 일정과 겹치지 않는지 확인해 주세요."); return; }
    const item = { ...form, title: form.title.trim(), id: editing ?? uuid() };
    setDraft(old => editing ? old.map(e => e.id === editing ? item : e) : [...old, item]);
    setEditing(null); setForm({ title: "", start: "09:00", end: "10:00", color: COLORS[2], notify: true }); setError(""); setMessage("변경한 시간표를 서버에 저장해 주세요.");
  };
  const beginEdit = (entry: Entry) => { setSelected(dayType); setEditing(entry.id); setForm({ title: entry.title, start: entry.start, end: entry.end, color: entry.color, notify: entry.notify }); editorRef.current?.scrollIntoView({ behavior: "smooth", block: "start" }); };
  const save = async () => {
    if (!loaded || saving || editing !== null) return;
    setSaving(true); setError(""); setMessage("");
    try {
      const result = requireHolidaySnapshot(await apiClient<Snapshot>("/timetable", { method: "PUT", body: {
        entries: sorted(drafts.weekday), holidayEntries: sorted(drafts.holiday), holidayOverrides: overrides,
        expectedRevision: snapshot.revision,
      } }));
      setSnapshot(result); setDrafts({ weekday: result.entries, holiday: result.holidayEntries }); setOverrides(result.holidayOverrides); setMessage("시간표를 저장했습니다. 모바일 앱에서 동기화하면 날짜에 맞는 알림이 설정됩니다.");
    } catch (e) { setError(e instanceof Error ? e.message : "시간표를 저장하지 못했습니다. 입력 내용은 화면에 유지됩니다."); }
    finally { setSaving(false); }
  };
  return (
    <div className="w-full max-w-3xl space-y-6 py-3 pb-16">
      <header className="flex flex-wrap items-end justify-between gap-3">
        <div><h1 className="text-2xl sm:text-3xl font-semibold">나의 하루 시간표</h1><p className="mt-2 text-stone-500">평일과 휴일의 업무 및 시작 시간을 관리하세요.</p></div>
        <button type="button" disabled={saving || loading} onClick={() => { if ((dirty || editing !== null || form.title.trim()) && !window.confirm("저장하지 않은 변경 사항을 버리고 다시 불러올까요?")) return; void load(); }} className="rounded-xl border border-stone-300 px-4 py-2 hover:bg-white">새로고침</button>
      </header>
      {error && <div role="alert" className="rounded-xl border border-rose-300 bg-rose-50 px-4 py-3 text-rose-800">{error}</div>}
      {message && <p role="status" className="text-sm text-stone-600">{message}</p>}
      {loading ? <p>시간표를 불러오는 중…</p> : !loaded ? <p>서버 연결을 확인하고 새로고침해 주세요.</p> : (
        <>
          <section className="rounded-3xl bg-white p-4 shadow-sm sm:p-5">
            <div className="flex items-center justify-between gap-3 text-sm">
              <p className="font-semibold">시간표 유형</p>
              {clock && <span className="text-stone-500">{localDateKey(clock)} · 오늘은 {todayType === "weekday" ? "평일" : "휴일"}</span>}
            </div>
            <div className="mt-3 grid grid-cols-2 gap-2 rounded-xl bg-stone-100 p-1" role="group" aria-label="시간표 유형 선택">
              {(["weekday", "holiday"] as const).map(type => <button key={type} type="button" disabled={saving} aria-pressed={dayType === type} onClick={() => selectDay(type)} className={`rounded-lg px-3 py-2 text-sm font-semibold ${dayType === type ? "bg-white shadow-sm text-stone-900" : "text-stone-500"}`}>{type === "weekday" ? "평일" : "휴일"}</button>)}
            </div>
            <p className="mt-3 text-xs text-stone-500">{dayType === "weekday" ? "공휴일이 아닌 월요일~금요일" : "토요일·일요일·한국 공휴일 및 직접 지정한 휴일"}에 적용됩니다.</p>
            {clock && !snapshot.holidayYears.includes(clock.getFullYear()) && <p role="status" className="mt-2 text-xs text-amber-700">올해 공휴일 자료가 없습니다. 주말과 직접 지정한 휴일만 적용됩니다.</p>}
          </section>
          <section className="rounded-3xl bg-white p-5 shadow-sm sm:p-8">
            <div className="mx-auto relative aspect-square w-[calc(100%-48px)] max-w-[340px]" role="img" aria-label={`24시간 중 ${formatMinutes(used)} 배정됨`}>
              <div className="absolute inset-0 rounded-full" style={{ background: gradient }} />
              <div className="absolute inset-[20%] flex flex-col items-center justify-center rounded-full bg-white text-center">
                <span className="text-xs text-stone-500">24시간 중</span>
                <span className="mt-1 text-3xl font-semibold">{Math.round(used / 1440 * 100)}%</span>
                <span className="text-sm text-stone-500">{formatMinutes(used)} 계획</span>
                {current && <span className="mt-3 max-w-[80%] truncate text-sm font-medium">{current.title} 진행 시간</span>}
              </div>
              {[0,6,12,18].map((hour, i) => <span key={hour} className="absolute text-xs font-semibold text-stone-700" style={{ top: i===0?"-16px":i===2?"calc(100% + 2px)":"50%", left:i===1?"calc(100% + 6px)":i===3?"-30px":"50%", transform:i%2===0?"translateX(-50%)":"translateY(-50%)" }}>{hour===0?"00":`${hour.toString().padStart(2,"0")}`}</span>)}
            </div>
            <p className="mt-10 text-center text-sm text-stone-500">위쪽이 00:00이며 시계 방향으로 24시간을 표시합니다. 회색은 미지정 시간입니다. 표시된 비율은 달성률이 아니라 계획된 시간 비율입니다.</p>
            <div className="mt-5 flex flex-wrap gap-2">{entries.map(e => <span key={e.id} className="inline-flex max-w-full items-center gap-2 break-all rounded-full bg-stone-100 px-3 py-1 text-xs"><span className="h-3 w-3 rounded-full" style={{background:e.color}} />{e.title}</span>)}</div>
          </section>
          <section ref={editorRef} className="scroll-mt-28 rounded-3xl bg-white p-5 shadow-sm sm:p-7">
            <h2 className="mb-4 text-xl font-semibold">업무 {editing ? "수정" : "추가"}</h2>
            <fieldset disabled={saving} className="grid gap-3 sm:grid-cols-2">
              <label className="sm:col-span-2 text-sm">업무 이름<input value={form.title} maxLength={80} onChange={e=>{setSelected(dayType);setForm(p=>({...p,title:e.target.value}));}} placeholder="예: 아침 운동" className="mt-1 w-full rounded-lg border p-3" /></label>
              <label className="text-sm">시작<input type="time" value={form.start} onChange={e=>setForm(p=>({...p,start:e.target.value}))} className="mt-1 w-full rounded-lg border p-3" /></label>
              <label className="text-sm">종료<input type="time" disabled={form.end === "24:00" || saving} value={form.end === "24:00" ? "" : form.end} onChange={e=>setForm(p=>({...p,end:e.target.value}))} className="mt-1 w-full rounded-lg border p-3" /><span className="mt-2 flex items-center gap-2"><input type="checkbox" checked={form.end === "24:00"} onChange={e=>setForm(p=>({...p,end:e.target.checked?"24:00":"23:59"}))} />자정 (24:00)</span></label>
              <div className="sm:col-span-2"><p className="mb-2 text-sm">색상</p><div className="flex flex-wrap gap-2">{COLORS.map(color=><button key={color} type="button" aria-label={`색상 ${color}`} aria-pressed={form.color===color} onClick={()=>setForm(p=>({...p,color}))} className={`h-9 w-9 rounded-full border-4 ${form.color===color?"border-stone-700":"border-white"}`} style={{background:color}} />)}</div></div>
              <label className="sm:col-span-2 flex items-center gap-2 text-sm"><input type="checkbox" checked={form.notify} onChange={e=>setForm(p=>({...p,notify:e.target.checked}))} />{dayLabel} 시작 시각에 모바일 알림</label>
            </fieldset>
            <div className="mt-5 flex gap-2"><button onClick={saveItem} disabled={saving || !valid(form)} className="rounded-xl bg-stone-800 px-5 py-3 text-white disabled:opacity-40">{editing?"수정 적용":"업무 추가"}</button>{editing && <button disabled={saving} onClick={()=>{setEditing(null);setForm({title:"",start:"09:00",end:"10:00",color:COLORS[2],notify:true});}} className="rounded-xl border px-5 py-3">취소</button>}</div>
          </section>
          <section className="rounded-3xl bg-white p-5 shadow-sm sm:p-7">
            <div className="flex items-center justify-between gap-3"><h2 className="text-xl font-semibold">{dayLabel} 시간표</h2><span className="text-sm text-stone-500">{entries.length}개 업무</span></div>
            {entries.length===0 ? <p className="py-10 text-center text-stone-500">등록된 일정이 없습니다. 이 유형의 시간표 알림은 발송되지 않습니다.</p> :
              <ol className="mt-5 space-y-3">{entries.map(e=><li key={e.id} className="flex flex-wrap items-center gap-2 rounded-xl border border-stone-200 p-3 sm:flex-nowrap sm:gap-3">
                <span className="h-12 w-1 shrink-0 rounded" style={{background:e.color}} />
                <div className="min-w-0 flex-1"><p className="break-words font-semibold">{e.title}</p><p className="text-sm text-stone-500">{e.start}–{e.end} · {formatMinutes(toMinute(e.end)-toMinute(e.start))} {e.notify?"· 🔔":"· 알림 꺼짐"}</p></div>
                <button disabled={saving} type="button" onClick={()=>beginEdit(e)} className="rounded-lg border px-3 py-2 text-sm">수정</button>
                <button disabled={saving} type="button" onClick={()=>{setDraft(p=>p.filter(i=>i.id!==e.id));if(editing===e.id)setEditing(null);setMessage("삭제 내용을 서버에 저장해 주세요.");}} className="rounded-lg border border-rose-200 px-3 py-2 text-sm text-rose-700">삭제</button>
              </li>)}</ol>}
          </section>
          <section className="rounded-3xl bg-white p-5 shadow-sm sm:p-7">
            <h2 className="text-lg font-semibold">직접 지정할 휴일</h2>
            <p className="mt-2 text-sm text-stone-500">연차나 개인 휴가 날짜에도 휴일 시간표를 적용할 수 있어요.</p>
            <div className="mt-4 flex items-end gap-2">
              <label className="flex-1 text-sm">날짜<input type="date" aria-label="직접 지정할 휴일 날짜" value={overrideDate} onChange={e => setOverrideDate(e.target.value)} disabled={saving} className="mt-1 w-full rounded-lg border p-3" /></label>
              <button type="button" disabled={saving || !overrideDate || overrides.includes(overrideDate) || overrides.length >= 366} onClick={addOverride} className="rounded-xl border px-4 py-3 text-sm disabled:opacity-40">추가</button>
            </div>
            <ul className="mt-3 space-y-2">{overrides.map(date => <li key={date} className="flex items-center justify-between rounded-lg bg-stone-50 px-3 py-2 text-sm"><span>{date}</span><button type="button" disabled={saving} aria-label={date + " 삭제"} onClick={() => setOverrides(old => old.filter(value => value !== date))} className="text-rose-700">삭제</button></li>)}</ul>
            <div className="mt-6 flex items-center justify-between gap-3 border-t pt-5"><p className="text-xs text-stone-500">변경 사항은 서버에 저장해야 모바일 앱에 반영됩니다.</p><button onClick={()=>void save()} disabled={!dirty||saving||editing!==null} className="shrink-0 rounded-xl bg-stone-800 px-5 py-3 text-white disabled:opacity-40">{saving?"저장 중…":"시간표 저장"}</button></div>
          </section>
          <section className="rounded-3xl border border-stone-200 bg-stone-50 p-5 sm:p-7" aria-labelledby="timetable-tips">
            <h2 id="timetable-tips" className="flex items-center gap-2 text-lg font-semibold"><span aria-hidden="true" className="flex h-6 w-6 items-center justify-center rounded-full border border-stone-400 text-sm">?</span> 시간표를 오래 유지하는 방법</h2>
            <p className="mt-2 text-sm text-stone-600">시간표는 하루를 통제하는 규칙이 아니라, 생활 패턴을 조정하는 도구예요.</p>
            <ul className="mt-4 list-disc space-y-2 pl-5 text-sm leading-relaxed text-stone-700">
              <li><strong>70~80%만 실천해도 성공</strong>으로 생각하세요. 100% 준수를 목표로 스트레스받지 않아도 됩니다.</li>
              <li><strong>휴식도 일정</strong>에 넣으세요. 비워둔 시간이 낭비는 아닙니다.</li>
              <li>못 지킨 계획을 <strong>무조건 다음 날로 넘기지 마세요.</strong> 필요 여부부터 다시 판단하세요.</li>
              <li><strong>실제 소요 시간</strong>을 간단히 메모하고, 다음 시간표의 길이를 조정하세요.</li>
              <li>시간표를 만드는 데 <strong>너무 오래 쓰지 마세요.</strong> 간단히 작성하고 사용하면서 다듬으세요.</li>
            </ul>
          </section>
        </>
      )}
    </div>
  );
}
