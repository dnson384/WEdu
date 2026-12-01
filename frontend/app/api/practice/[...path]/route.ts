import { NextRequest, NextResponse } from "next/server";
import { isAxiosError } from "axios";
import { PracticeRepositoryImpl } from "@/infrastructure/repositories/PracticeRepositoryImpl";
import { PracticeRequestUsecase } from "@/usecases/exam/PracticeRequestUsecase";
import { PracticeMethod } from "@/domain/repositories/IPracticeRepository";

export const runtime = "nodejs";
export const maxDuration = 360;

const routes: Record<PracticeMethod, RegExp[]> = {
  GET: [
    /^exam\/[^/]+\/practice$/,
    /^exam-attempts$/,
    /^exam-attempts\/[^/]+$/,
    /^moderator\/question-answers$/,
    /^moderator\/question-answers\/[^/]+$/,
  ],
  POST: [
    /^exam\/[^/]+\/attempts$/,
    /^exam-attempts\/[^/]+\/retry-answers$/,
    /^moderator\/question-answers\/[^/]+\/(approve|needs-attention)$/,
  ],
  PATCH: [/^moderator\/question-answers\/[^/]+$/],
};
async function handle(
  req: NextRequest,
  context: { params: Promise<{ path: string[] }> },
) {
  const method = req.method as PracticeMethod;
  const { path } = await context.params;
  if (
    path.some(
      (segment) =>
        !segment ||
        segment === "." ||
        segment === ".." ||
        /[\\/?#]/.test(segment),
    ) ||
    !routes[method]?.some((rule) => rule.test(path.join("/")))
  )
    return NextResponse.json(
      { message: "Không tìm thấy API" },
      { status: 404 },
    );
  const token = req.cookies.get("accessToken")?.value;
  if (!token)
    return NextResponse.json(
      { message: "Vui lòng đăng nhập" },
      { status: 401 },
    );
  try {
    const query = new URLSearchParams();
    for (const key of ["page", "examId"]) {
      const value = req.nextUrl.searchParams.get(key);
      if (value !== null) query.set(key, value);
    }
    const destination =
      path.map(encodeURIComponent).join("/") + (query.size ? `?${query}` : "");
    const multipart = req.headers
      .get("content-type")
      ?.startsWith("multipart/form-data");
    const body =
      method === "GET"
        ? undefined
        : multipart && method === "PATCH" && path[0] === "moderator"
          ? await req.formData()
          : await req.json();
    const result = await new PracticeRequestUsecase(
      new PracticeRepositoryImpl(),
    ).execute<unknown>(method, destination, token, body);
    const headers = { "Cache-Control": "private, no-store" };
    if (result === "" || result === undefined || result === null)
      return new NextResponse(null, {
        status: 204,
        headers,
      });
    return NextResponse.json(result, {
      status: 200,
      headers,
    });
  } catch (error) {
    if (error instanceof SyntaxError)
      return NextResponse.json(
        { message: "Dữ liệu không hợp lệ" },
        { status: 400 },
      );
    const payload = isAxiosError(error) ? error.response?.data : undefined;
    return NextResponse.json(
      {
        message:
          typeof payload?.message === "string"
            ? payload.message
            : "Chưa thể kết nối dịch vụ làm bài. Bạn có thể gửi lại cùng bài nộp để kiểm tra kết quả.",
        code: typeof payload?.code === "string" ? payload.code : undefined,
        attemptId:
          typeof payload?.attemptId === "string"
            ? payload.attemptId
            : undefined,
      },
      {
        status: isAxiosError(error) ? error.response?.status || 502 : 500,
        headers: { "Cache-Control": "private, no-store" },
      },
    );
  }
}
export const GET = handle;
export const POST = handle;
export const PATCH = handle;
