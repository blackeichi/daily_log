import { NextRequest } from "next/server";
import { backendFetch, createResponse, handleRouteError } from "@/lib/api/server";

export async function GET() {
  try {
    const { data, cookies } = await backendFetch("/timetable");
    return createResponse(data, cookies);
  } catch (error) {
    return handleRouteError(error);
  }
}

export async function PUT(request: NextRequest) {
  try {
    const body = await request.json();
    const { data, cookies } = await backendFetch("/timetable", { method: "PUT", body });
    return createResponse(data, cookies);
  } catch (error) {
    return handleRouteError(error);
  }
}
