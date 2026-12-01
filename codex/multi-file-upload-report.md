# Upload nhiều file vào ngân hàng — 2026-11-29

## Hành vi

Trước: input chỉ chọn một file; cả chọn và kéo thả lấy files[0]; upload thành công reset toàn form. Sau: chọn/kéo thả nhiều DOCX, chọn thêm, xóa từng file hoặc toàn danh sách; validation độc lập từng file (.docx không phân biệt hoa thường, không rỗng, ≤50 MiB). Lựa chọn trùng name/size/lastModified/type được bỏ qua trong danh sách, không phải dedupe nội dung.

Upload tuần tự qua API một file hiện có, dùng chung môn học; khóa môn học sau khi bắt đầu đợt tải, xóa hết danh sách để đổi. File lỗi không chặn các file sau, retry chỉ file queued/error. Giữ kết quả success, lỗi cụ thể từng file và tổng số theo trạng thái; không gửi lại file success/invalid. Xóa danh sách chỉ giải phóng lựa chọn trên UI, không xóa object S3. Danh sách chưa lưu qua tải lại trang.

Không thay backend, method/path, DTO, multipart file/subject, response S3 key, database hoặc importer/moderation. Lỗi mạng mất phản hồi vẫn có khả năng tạo thêm bản khi retry vì API hiện không có idempotency.

## File thay đổi trong task này

| File | Thay đổi |
| --- | --- |
| [upload/page.tsx](<../frontend/app/(site)/upload/page.tsx>) | Input multiple, danh sách, khóa môn học theo đợt tải, tổng kết và retry. |
| [useUploadToQuestionBank.ts](../frontend/presentation/hooks/QuestionBank/useUploadToQuestionBank.ts) | State nhiều file, chọn/kéo thả/thêm/xóa, khóa thao tác, điều phối queue và giữ môn học. |
| [QuestionBankUploadList.tsx](../frontend/presentation/components/QuestionBank/QuestionBankUploadList.tsx) | Component render danh sách/trạng thái/lỗi và thao tác xóa. |
| [questionBankUpload.ts](../frontend/presentation/utils/questionBankUpload.ts) | Types trạng thái, validation và upload tuần tự có boundary để giả lập. |
| [development-decisions.md](development-decisions.md) | Ghi phạm vi được confirm. |
| [business-flows.md](business-flows.md) | Đồng bộ luồng chọn/upload/retry. |
| [module-map.md](module-map.md) | Đồng bộ quan hệ page/hook/utils/component. |
| [source-catalog.md](source-catalog.md) | Bổ sung symbols mới. |
| [current-status.md](current-status.md) | Trạng thái triển khai và validation. |
| [multi-file-upload-report.md](multi-file-upload-report.md) | Báo cáo task, inventory và kết quả kiểm tra. |

Các thay đổi làm đề từ task trước được giữ nguyên, không thuộc scope upload này.

## Validation

- `npx.cmd --no-install prettier --write "app/(site)/upload/page.tsx" presentation/hooks/QuestionBank/useUploadToQuestionBank.ts presentation/components/QuestionBank/QuestionBankUploadList.tsx presentation/utils/questionBankUpload.ts` — đạt.
- `npx.cmd --no-install eslint "app/(site)/upload/page.tsx" presentation/hooks/QuestionBank/useUploadToQuestionBank.ts presentation/components/QuestionBank/QuestionBankUploadList.tsx presentation/utils/questionBankUpload.ts` — đạt, không lỗi/cảnh báo.
- `npx.cmd --no-install tsc --noEmit --incremental false` — đạt.
- Harness tạm qua Node + TypeScript transpileModule, không tạo framework/dependency hoặc file test trong repo: validation từng file, boundary 50 MiB, upload tuần tự (tối đa một request cùng lúc), lỗi một file vẫn tiếp tục, bỏ qua invalid, retry chỉ file lỗi, response rỗng và lỗi mạng — đạt. Không gọi dịch vụ thật.
- `npm.cmd run build` — đạt ngoài sandbox; `git diff --check` và links trong inventory — đạt.
- Chưa browser end-to-end/S3 thật. Không chạy backend tests vì không sửa backend/contract.

## Ngoài phạm vi

Không thêm bulk endpoint, server queue, resume qua refresh, idempotency nội dung hoặc thay đổi duyệt/import. Không commit/push. Lỗi mạng sau khi server nhận file vẫn cần người dùng cân nhắc trước khi retry.
