import {
  IPracticeRepository,
  PracticeMethod,
} from "@/domain/repositories/IPracticeRepository";

export class PracticeRequestUsecase {
  constructor(private readonly repository: IPracticeRepository) {}
  execute<T>(
    method: PracticeMethod,
    path: string,
    token: string,
    body?: unknown,
  ): Promise<T> {
    return this.repository.request<T>(method, path, token, body);
  }
}
