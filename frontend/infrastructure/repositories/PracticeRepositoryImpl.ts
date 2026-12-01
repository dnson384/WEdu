import axios from "axios";
import {
  IPracticeRepository,
  PracticeMethod,
} from "@/domain/repositories/IPracticeRepository";

export class PracticeRepositoryImpl implements IPracticeRepository {
  async request<T>(
    method: PracticeMethod,
    path: string,
    accessToken: string,
    body?: unknown,
  ): Promise<T> {
    const base =
      process.env.NODE_ENV === "development"
        ? process.env.NEXT_PUBLIC_BACKEND_DEV_URL
        : process.env.NEXT_PUBLIC_BACKEND_PROD_URL;
    const { data } = await axios.request<T>({
      method,
      url: `${base}/${path}`,
      data: body,
      headers: { Authorization: `Bearer ${accessToken}` },
      timeout:
        method === "POST" &&
        /^(exam\/[^/]+\/attempts|exam-attempts\/[^/]+\/retry-answers)$/.test(
          path.split("?")[0],
        )
          ? 330000
          : 20000,
    });
    return data;
  }
}
