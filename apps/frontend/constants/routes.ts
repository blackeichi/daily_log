export const ROUTE = {
  HOME: "/home",
  LOGIN: "/login",
  SIGNUP: "/signup",
  TODO: "/todo",
  TIMETABLE: "/timetable",
  DIET: "/diet",
  LOG: "/log",
  POMODORO: "/pomodoro",
  STOCKS: "/stocks",
  BUDGET: "/budget",
  PROFILE: "/profile",
  // ENGLISH: "/english",
};

export const MENU_LIST = [
  { id: "HOME", name: "🏠 홈", href: ROUTE.HOME },
  { id: "TODO", name: "📋 To-Do", href: ROUTE.TODO },
  { id: "TIMETABLE", name: "🕒 시간표", href: ROUTE.TIMETABLE },
  { id: "LOG", name: "📓 로그", href: ROUTE.LOG },
  { id: "DIET", name: "📅 DIET", href: ROUTE.DIET },
  { id: "POMODORO", name: "⏱ 포모도로", href: ROUTE.POMODORO },
  { id: "STOCKS", name: "📈 주식", href: ROUTE.STOCKS },
  { id: "BUDGET", name: "💰 고정지출", href: ROUTE.BUDGET },
  // { id: "ENGLISH", name: "🗽 ENGLISH", href: ROUTE.ENGLISH },
  { id: "PROFILE", name: "🪪 프로필", href: ROUTE.PROFILE },
];

export const IS_REDIRECTED = "is_redirected";
