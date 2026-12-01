export type PracticeMethod = "GET" | "POST" | "PATCH";
export interface IPracticeRepository {
  request<T>(
    method: PracticeMethod,
    path: string,
    accessToken: string,
    body?: unknown,
  ): Promise<T>;
}
