# WEdu Development Decisions

## Tối ưu sinh câu hỏi thiếu chunk/parallel/regenerate và chuỗi timeout — 2027-01-01

User duyệt **phương án A** và yêu cầu cập nhật luôn timeout sau lỗi `502` khi sinh câu hỏi thiếu:

- Chỉ tối ưu nội bộ `ai-agent-service` theo kiến trúc của sinh đáp án: chia slot theo chunk ≤5, worker động `(3, 5, 7, 10)` theo `ceil(chunks/workers) * (120 * 2 + 45) <= 285`, mỗi vòng 1 call sinh câu/chunk + 1 call blind-solve gom cả chunk, regen riêng từng slot tối đa `3` vòng (1 sinh + 3 regen) với reason cụ thể cuối cùng, call cap động `chunks * 2 * (1 + max_regen_rounds)`. Giữ nguyên contract thành công `questions + usage`, fail-fast `502` có cấu trúc, **không trả partial**, không đổi HTTP route/DTO public của backend, không lưu DB/schema hay retry semantics; backend vẫn `AiUsageService.begin/complete` một lần/batch và `validateGeneratedQuestions`.
- Bổ sung env `AI_AGENT_QUESTION_TIMEOUT_SECONDS=120` (per call), `AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS=285` (wall guard), `AI_AGENT_QUESTION_MIN_CALL_SECONDS=45`, `AI_AGENT_QUESTION_MAX_REGEN_ROUNDS=3`, `AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS` (unset → động). Legacy `AI_AGENT_TIMEOUT_SECONDS=30`, `AI_AGENT_MAX_REGEN_ROUNDS=2`, `AI_AGENT_MAX_TOTAL_LLM_CALLS=30` vẫn đọc trong `Settings` để tương thích (timeout 30s còn dùng cho chấm trả lời ngắn) nhưng endpoint sinh câu dùng bộ `AI_AGENT_QUESTION_*`.
- Chuỗi timeout đã duyệt: agent wall `285s` → Java `ai.agent.timeout-seconds: 300` (connect `5s`/read `300s`) → BFF Axios `350000ms` → Next route `maxDuration=360`. Backend dùng chung `AiAgentErrorBodyFormatter` để log an toàn `detail.message` + tối đa 5 `missing[].reason` (≤200 ký tự), không log secret/prompt/HTML. Không đổi frontend UI hay schema MongoDB. [Contract](../ai-agent-service/docs/contracts/generate-missing-question.md), [trạng thái](current-status.md#tối-ưu-sinh-câu-hỏi-thiếu-chunkparallelregenerate-và-chuỗi-timeout--2027-01-01).

## 3 vòng regenerate riêng cho từng câu đáp án — 2026-12-30

User duyệt phương án 1 (1 lần sinh đầu + 3 lần regen/câu = tối đa 4 lần thử/câu) sau khi một đề phải sinh lại 4 lần mới đủ đáp án; thay cho giới hạn 2 vòng/chunk trước đó:

- `GenerateAnswersUsecase._run_chunk` đếm `regen_left` riêng cho từng `id` trong chunk (mặc định `AI_AGENT_ANSWER_MAX_REGEN_ROUNDS=3`, tách khỏi `AI_AGENT_MAX_REGEN_ROUNDS=2` của `/ai/generate-missing-question`); câu hợp lệ rời pending ngay, câu hết lượt không chặn câu khác cùng chunk.
- Khi một câu hết 3 vòng regen, `missing[].reason` là reason cụ thể cuối cùng (`unanswerable`, lỗi validate/JSON, `DeepSeek trả HTTP ...`, timeout/kết nối...) thay vì ghi đè bằng thông báo chung `Không thể sinh đủ đáp án hợp lệ sau số vòng lặp cho phép`; chỉ fallback thông báo chung khi không có reason.
- Call cap động `ceil(N/5) * (1 + max_regen_rounds)` với regen mặc định 3 → 28 câu (6 chunk) = 24 call, trần 100 lệnh hỏi (~70 câu, 14 chunk) = 56 call; override bằng `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS`. Giữ nguyên worker/timeout/partial/retry/backend/HTTP contract; không tự retry kết quả mơ hồ. [Contract](../ai-agent-service/docs/contracts/generate-answers.md), [trạng thái](current-status.md#tối-ưu-batch-sinh-đáp-án-chunk-5-câu-trần-100-lệnh-hỏi-và-partial-retry-b2--2026-12-29--cập-nhật-2026-12-30).

## Chấp nhận trả/lưu đáp án một phần (B2) và tối ưu worker/timeout — 2026-12-30

User chọn **B2** sau khi phân tích 2 log `ReadTimeout` (`remaining=8.2s`/`31.1s` do `httpx read` bị bóp bởi trần cộng dồn 120s của chunk 3 vòng + `resolve_chunk_workers(6)=3` chạy 2 wave), thay cho quyết định fail-fast `502`/không partial trước đó:

- Agent trả `200` với `answers` (tập con theo thứ tự request) + `missing[{id, reason}]` + `usage` tổng hợp; backend lưu từng đáp án hợp lệ (`READY`/`PENDING_REVIEW`), đánh dấu câu thiếu `FAILED` (lỗi AI/validate xác định) hoặc `UNKNOWN` (timeout/wall-clock/kết nối), trả `503` mã mới `ANSWER_GENERATION_INCOMPLETE` với message chung; retry chỉ gửi các câu chưa có đáp án `READY`. Không tự retry kết quả mơ hồ; lỗi transport/crash bất ngờ (Java timeout, 5xx, connect, budget khởi tạo, `buildRequests` lỗi) vẫn fail-all an toàn. Không đổi route/DTO public, code lỗi 503 hiện có hay schema Mongo.
- `AI_AGENT_ANSWER_TIMEOUT_SECONDS=120` áp **cho từng LLM call** (bỏ trần cộng dồn 120s/chunk); `AI_AGENT_ANSWER_MIN_CALL_SECONDS=45` (không phát HTTP nếu `batch_remaining < 45s`); `resolve_chunk_workers` chọn nhỏ nhất trong `(3, 5, 7, 10)` sao cho `ceil(chunks / workers) * (120 + 60) <= 285` → 6 chunk dùng 7 worker (1 wave); log bổ sung `batch_elapsed`/`chunk_elapsed`. Giữ nguyên chuỗi timeout 360s/360s/350s/340s/300s/285s/360s và `AI_AGENT_TIMEOUT_SECONDS=30`.
- Call cap động `ceil(N/5) * (1 + max_regen_rounds)`, override bằng `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS` (regen mặc định của đáp án được nâng lên 3 vòng/câu theo mục 3 vòng regenerate ngày 2026-12-30); không log secret/URL/body/`imageDataUrls`. [Contract](../ai-agent-service/docs/contracts/generate-answers.md), [trạng thái](current-status.md#tối-ưu-batch-sinh-đáp-án-chunk-5-câu-trần-100-lệnh-hỏi-và-partial-retry-b2--2026-12-29--cập-nhật-2026-12-30).

## Tối ưu batch sinh đáp án: chunk 5 câu và trần 100 lệnh hỏi — 2026-12-29

User duyệt phương án khắc phục `BadGateway`/`ReadTimeout` cho đề ~28 câu (40 lệnh hỏi) và đồng bộ chuỗi timeout:

- Bỏ `max_length=50` ở `GenerateAnswersRequest` (`Field(min_length=1)`); trần **100 lệnh hỏi cho tổng đề** (không phải 100 câu/mỗi lesson; 1 câu Đúng sai = 4 lệnh hỏi, MC/Trả lời ngắn = 1) chặn ở FE (`draft.schema.ts`, `generate.schema.ts`, `useExamStructure.ts`, `useAlreadyStructure.ts`) và BE (`DraftUsecase.createDraft`, `ExamUsecase.generateExam`).
- Chia `requests` thành chunk ≤5 câu: **1 chunk = 1 agent loop** (sinh → verify → regenerate tối đa 2 vòng; **đã nâng lên 3 vòng/câu theo mục 3 vòng regenerate ngày 2026-12-30**), **1 LLM call/trả `{"answers":[{"id","answer"},...]}` đủ id** cho mỗi vòng; `max_tokens=12288`, `finish_reason == "stop"`. Chunk chạy song song với worker động (`resolve_chunk_workers`); timeout per-call và công thức worker đã được cập nhật ở quyết định B2 ngày 2026-12-30.
- Call cap động `ceil(N/5) * (1 + max_regen_rounds)`, override bằng `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS` (xóa/tăng nếu env deploy còn `30`). Bỏ `AI_AGENT_ANSWER_MAX_WORKERS`.
- Chuỗi timeout: browser/Next 360s/360s, BFF Axios `350000`ms, `REQUEST_NANOS=340s`, `ANSWER_NANOS=300s`, Java `ai.agent.answer-timeout-seconds: 300` (connect 5s), agent wall guard `285s`, `claimAnswer` lease `360s`; `AI_AGENT_TIMEOUT_SECONDS=30` giữ nguyên cho `/ai/generate-missing-question` và chấm trả lời ngắn.
- Giữ Option A (Java đọc S3 → `imageDataUrls`), response mảng phẳng `answers[{id,answer}]` theo thứ tự request kèm `usage` tổng hợp, không tự retry kết quả mơ hồ, log lỗi an toàn hai phía, không đổi route/DTO public hay schema Mongo. **Bị supersede bởi B2 ngày 2026-12-30:** thay fail-fast `502`/không partial bằng `200` kèm `missing` và lưu đáp án một phần. [Contract](../ai-agent-service/docs/contracts/generate-answers.md), [trạng thái](current-status.md#tối-ưu-batch-sinh-đáp-án-chunk-5-câu-trần-100-lệnh-hỏi-và-partial-retry-b2--2026-12-29--cập-nhật-2026-12-30).

## Chuyển sinh đáp án sang ai-agent-service — 2026-12-28

User duyệt chuyển toàn bộ sinh đáp án từ Java sang [ai-agent-service](../ai-agent-service) với luồng: submit → backend gom câu hỏi → gọi một batch tới `POST /ai/generate-answers` → agent sinh/kiểm tra/sinh lại đáp án có kiểm soát → trả danh sách đáp án khớp `id` kèm `usage` tổng hợp → backend validate rồi lưu `READY`/`PENDING_REVIEW` chờ moderator. Giữ nguyên snapshot/claim/retry/chấm điểm/duyệt, gate budget `AiUsageService.begin/complete` một lần cho cả batch (option a, agent không ghi usage DB Java), không tự retry khi kết quả AI mơ hồ, không đổi frontend hoặc schema MongoDB.

Phương án đã chốt: (1) Ảnh S3 theo **Option A** — Java đọc S3 qua `AIImageService.dataUrl` và gửi `imageDataUrls` (`media/...` → `data:image/...;base64,...`), Python không cần AWS credential; (2) fail-fast **toàn batch**, không lưu partial: bất kỳ lỗi/timeout/thiếu đáp án/validate sai đều đánh dấu mọi câu đã claim là `FAILED` hoặc `UNKNOWN`, bài vẫn lưu `WAITING_ANSWERS` để người dùng chủ động retry. Timeout/giới hạn đã duyệt: browser/Next/BFF 360s/360s/330s, `REQUEST_NANOS` 300s, `ANSWER_NANOS` 120s, lease `claimAnswer` 150s, `ai.agent.answer-timeout-seconds` connect 5s/read 110s (giữ 120s cho `/ai/generate-missing-question`), agent → DeepSeek 30s/call (`AI_AGENT_TIMEOUT_SECONDS`), wall guard 90s (`AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS`), `AI_AGENT_MAX_REGEN_ROUNDS=2`, `AI_AGENT_ANSWER_MAX_WORKERS=4` và **bổ sung 2026-12-28**: `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS` mặc định động `len(requests) * (1 + max_regen_rounds)` (28 câu → 84 call, trần 50 item → 150 call; env set số để override), kèm log 502 an toàn hai phía (Java đọc `detail.message`/`missing[].reason`, Python phân biệt lỗi HTTP/timeout DeepSeek trong `reason`). Các timeout/wall guard 90s, lease 150s, fail-fast không partial giữ nguyên (toàn bộ timeout và chính sách partial sau đó được thay bởi mục 2026-12-29 và B2 2026-12-30). `DEEPSEEK_MODEL` nên khớp `deepseek-flash` của bảng giá backend. `AIShortAnswerGradingService` tiếp tục dùng `AIAnswerGenerationService.request()`; `AIAnswerGenerationService.generate()` không còn được luồng submit gọi và đã bị xóa 2026-12-31. Đây là ngoại lệ có chủ đích cho endpoint sinh đáp án, không mở rộng retry/timeout policy chung theo mục 8. [Contract](../ai-agent-service/docs/contracts/generate-answers.md), [trạng thái](current-status.md#chuyển-sinh-đáp-án-sang-ai-agent-service--2026-12-28).

## Agent verify câu hỏi thiếu (CCAR-F) — 2026-12-25

User duyệt triển khai luồng verify câu hỏi AI thiếu (tham chiếu cách làm CCAR-F/agent loop có kiểm soát) cho scope sinh câu thiếu, với các quyết định: (1) Usage/budget chọn phương án (a): Java giữ gate/budget hiện có (`AiUsageService.begin/complete`) — `QuestionService` begin trước khi gọi agent-service, agent trả `usage` tổng hợp của toàn batch, Java complete một lần cho batch; agent không ghi DB usage Java. (2) Cạn `max_iterations` (`max_regen_rounds`) thì fail-fast trả lỗi có cấu trúc, không trả partial, không bịa câu, không lưu. (3) Check trùng theo `template + variables` (chuẩn hóa template/variables). (4) Blind-solve chỉ validate nội bộ, không lưu đáp án; chấp nhận giới hạn ảnh là mô tả text (`variables.image`), không đọc S3 object thật. (5) 1 batch = 1 lần Java gọi `POST /ai/generate-missing-question` cho một lượt bù câu thiếu; trong batch có nhiều `requests[]` và nhiều LLM call; mặc định `max_regen_rounds=2`, `max_total_llm_calls_per_batch=30`.

Phạm vi duyệt: `ai-agent-service` thực hiện agent loop (generate → validate cấu trúc/metadata/placeholder → check trùng template+variables với existing và câu mới đã accept → blind-solve khả năng giải/đáp án duy nhất → regenerate chỉ câu lỗi/thiếu) và backend nối adapter cho luồng `QuestionService.generateExamQuestions` (sinh câu thiếu PLUS). Java vẫn validate count/order/spec, lưu `PENDING_REVIEW` + `QuestionsReview` trong transaction ngắn, Telegram best-effort như cũ. Không đổi frontend/exporter/schema DB, không lưu đáp án blind-solve, không đổi luồng moderator regenerate hiện có. Đây là ngoại lệ có chủ đích, chỉ cho endpoint/luồng sinh câu thiếu này, so với `AI validation/retry` đang `DEFERRED` ở mục 8; không mở rộng retry/timeout policy chung cho toàn bộ AI.

## Endpoint AI Agent sinh câu thiếu — 2026-12-24

User yêu cầu tạo `POST /ai/generate-missing-question` trong `ai-agent-service` để backend gọi sau này, với điều kiện bắt buộc tạo `.venv` riêng trước khi implement. Phương án đã duyệt: Python FastAPI, `.venv` riêng cài `requirements.txt`; scaffold hợp đồng + stub (chưa gọi LLM, không sinh câu giả, trả `200 {"questions": []}`), nhận batch `{"requests": [GenerateQuestionRequestDTO...]}` khớp DTO backend gồm `existingQuestions` và trả `{"questions": [AIQuestionResponseDTO...]}` khớp `AIListQuestionsResponseDTO`; auth nội bộ `X-Internal-Api-Key` đối chiếu `AI_AGENT_INTERNAL_API_KEY` (fail-fast khi thiếu, không log secret). Không đổi backend/frontend/exporter/schema/prompt DeepSeek hiện có; khi nối backend sau này cần thay adapter gọi service và bổ sung triển khai LLM/usage. [Contract](../ai-agent-service/docs/contracts/generate-missing-question.md), [trạng thái](current-status.md#endpoint-ai-agent-sinh-câu-thiếu--2026-12-24).

## Chấm điểm theo tỷ lệ định dạng 45/40/15 — 2026-12-21

User duyệt phương án A: cố định điểm tối đa từng định dạng là 4,5/4/1,5 trên thang 10, lấy điểm phần chia cho số câu thực tế thuộc định dạng đó. Sử dụng cùng cấu hình tỷ lệ với thuật toán tạo ma trận. Với câu đúng/sai, điểm mỗi mệnh đề bằng điểm tối đa câu chia số mệnh đề. Với N phải làm tròn, tỷ lệ điểm chấm vẫn cố định 45/40/15, điểm ma trận Word vẫn tính lệnh hỏi 10/N theo số phân bổ thực tế. Áp dụng cho lần chấm mới và khi nghiệp vụ hiện hành yêu cầu chấm lại. Không backfill điểm lịch sử. Điều kiện đủ ba loại để luyện tập, AI accepted/không accepted và quyền giữ theo quyết định hiện tại. Thay quyết định giữ 3/4/3 của các mục trước.

## Phân bổ lệnh hỏi khi tạo đề — 2026-12-21

User đã duyệt tỷ lệ mục tiêu toàn đề 45/40/15 theo định dạng và 40/30/22,5/7,5 theo mức độ. N động từ questionsCount, tối thiểu 3 theo cấu hình hiện có. Một câu đúng/sai bằng 4 lệnh hỏi, các loại còn lại bằng 1. Tối thiểu hóa tổng bình phương sai lệch theo từng nhóm, ưu tiên thứ tự định dạng/mức độ khi hòa. Mức độ phải khả thi với các câu đúng/sai nguyên vẹn. Cho phép thiếu định dạng khi nghiệm tối ưu yêu cầu, giữ điều kiện luyện tập và chấm 3/4/3. FREE thiếu câu vẫn lưu snapshot kế hoạch và báo thiếu. PLUS kiểm tra AI đủ số câu và metadata trước khi ghi. selectedCount và limit giữ số câu thực tế, ma trận hiển thị/xuất quy đổi lệnh hỏi kể cả đề cũ. Nháp cũ cần sinh lại ma trận/đặc tả khi phân bổ lệch. Không migration/schema/options/API shape hoặc thay đổi đề đã lưu. Ngoại lệ đã duyệt cho mục 10/11 FROZEN và quyết định xuất ma trận trước đây. Giữ gộp Vận dụng cao ở Word. [MatrixAllocation](../backend/src/main/java/com/wedu/exam_creation/common/util/MatrixAllocation.java).

## Gộp kết quả làm đề vào ExamAttempts — 2026-12-20

User xác nhận bỏ ExamResults vì quan hệ với ExamAttempts là 1–1. Giữ hai collection QuestionAnswers và ExamAttempts; result nhúng chứa status, total, scores và gradedAt. Khi chấm lại cập nhật result tại chỗ, giữ điểm gần nhất nếu lỗi. Giữ HTTP DTO/frontend và cơ chế claim/chấm lại. Chuyển đổi dữ liệu từ resultId/scores cùng ExamResults sang result nhúng trong bước bảo trì riêng, giữ các lần làm bài và đáp án. Quyết định này thay thế phần quyết định tách ExamResults ở bên dưới.

## Đồng bộ tài khoản PLUS hết hạn — 2026-12-20

User duyệt chuyển accountType lưu trong Users từ PLUS thành FREE tự động mỗi 60 giây khi plusExpiresAt đã qua hoặc bằng hiện tại. Giữ ngày hết hạn và PLUS legacy không có thời hạn. Backend tiếp tục tính quyền hiệu lực khi đọc DTO trong khoảng chờ đồng bộ. Job độc lập với VNPay; điều kiện thời hạn nằm trong lệnh cập nhật để bảo vệ tài khoản gia hạn đồng thời. Quyết định này bổ sung cơ chế lưu trạng thái sau hết hạn cho quyết định Payment/PLUS tại mục 17.

## Đơn giản hóa dữ liệu làm đề — 2026-12-20

User duyệt ba collection: QuestionAnswers dùng trực tiếp ID câu hỏi, ExamAttempts lưu snapshot lần làm và ExamResults lưu một tổng điểm hiện hành cho mỗi lần làm. Câu đã APPROVED hiện không được chỉnh sửa. Bỏ revision đáp án, history và signature kết quả. Dùng updatedAt làm CAS khi moderator sửa/duyệt. Chấm lại bài liên quan sau sửa/duyệt, cập nhật điểm tại chỗ và giữ kết quả gần nhất nếu AI lỗi. Giữ lịch sử các lần nộp, quyền/PLUS và quy tắc chấm 3/4/3. User chọn reset dữ liệu practice cũ trong bước bảo trì riêng. [Schema và thao tác bảo trì](database-schema.md#dữ-liệu-làm-đề--2026-12-20). Quyết định này thay thế các quyết định lưu đáp án theo contentVersion và lịch sử revision điểm ở các mục trước.

## Chuẩn hóa email đầu vào và OTP email — 2026-12-02

User duyệt chuẩn hóa email đầu vào đăng ký/đăng nhập trước validation: trim + lowercase, giữ dấu chấm/+tag. Thêm AuthOtpRateLimits.email bằng _id; giữ CAS, hạn mức OTP và TTL. Không migration DB thật.

## Upload nhiều DOCX vào ngân hàng — 2026-11-29

User đã confirm: chọn/kéo thả nhiều DOCX, danh sách có xóa từng file, kiểm tra .docx/không rỗng/≤50 MiB từng file, upload tuần tự qua API một file hiện có. Kết quả độc lập theo file; retry chỉ file lỗi, không tự gửi lại file thành công. Môn học giữ chung cho danh sách sau khi bắt đầu upload; xóa hết danh sách để đổi môn. Không đổi backend/API/schema, importer/Pandoc hoặc workflow moderator. [Implementation/validation](multi-file-upload-report.md).

## AI chấm mọi câu trả lời ngắn có nội dung — 2026-12-01

User confirm thay đối chiếu chuỗi/số của câu trả lời ngắn bằng AI đánh giá theo đáp án tham chiếu: APPROVED là chuẩn chính thức, chưa duyệt là chuẩn dự kiến; thiếu đáp án vẫn tạo đáp án trước. Chấp nhận diễn đạt/công thức/đơn vị tương đương khi đúng ý nghĩa và yêu cầu của chuẩn; AI chỉ kết luận accepted/reason, backend cho đủ điểm hoặc0 theo phân bổ hiện tại. Bỏ trống0 không gọi AI. Lưu đánh giá theo snapshot/response/revision/chuẩn và phiên bản grader để retry dùng lại; duyệt/sửa phải đánh giá lại. AI lỗi giữ bài, không cho điểm0 giả; chấm lại lỗi giữ kết quả cũ. AI nằm ở module ai, practice điều phối/lưu/tính điểm. [Files và validation](short-answer-ai-grading-report.md).

## Xác nhận trên nền xem trước đề — 2026-12-01

User confirm điều chỉnh vị trí xác nhận: nhấn Làm đề trên preview chỉ mở modal ở trên trang hiện tại, làm tối/mờ nền. Không/Escape đóng modal và giữ vị trí trang; Có mới chuyển practice, không hỏi lại. Direct URL practice vẫn xác nhận. Không đổi API/schema/backend. Quyết định này thay thế vị trí modal trong luồng xác nhận trước đó. [Files/validation](practice-preview-confirmation-report.md).

## Xác nhận Có/Không trước khi làm bài — 2026-12-01

User confirm bỏ màn Sẵn sàng làm bài và thay bằng hộp Bạn có muốn bắt đầu làm bài? chỉ có Có/Không. Có bắt đầu câu hỏi/tracking, Không hoặc Escape quay về chi tiết đề. Chỉ mở sau khi prepare thành công và đủ điều kiện; giữ lỗi/blocked/loading và submit/chấm/lưu hiện tại. [Files/validation](practice-start-confirmation-report.md).

## Đồng bộ lịch sử làm đề — 2026-11-30

User confirm đồng bộ lịch sử với trang kết quả: PracticeShell wide, card bài nộp có điểm/badge/ngày/nút Xem kết quả, trạng thái chính thức xanh lá/dự kiến amber, chưa có điểm hiển thị rõ; loading/error/retry/empty và pagination đồng bộ. Giữ examId filter, lịch sử, route/API/schema/backend. [Files/validation](attempt-history-ui-report.md).

## Đồng bộ điểm vào làm đề tại chi tiết đề — 2026-11-30

User confirm đồng bộ phần làm đề tại exam/{examId}: card riêng trong sidebar, nút xanh dương hệ thống, lịch sử dạng nút phụ có viền, loading spinner và khung lỗi/lý do chưa đủ điều kiện. Tách query sang usePracticeEntry, giữ quyền/điều kiện/cache/prepare/điều hướng và xuất/xóa đề; không đổi backend/API/schema. [Files và validation](practice-entry-ui-report.md).

## Hoàn tác xanh lá và tô lựa chọn đúng/sai — 2026-11-30

User confirm rollback trạng thái Đúng về xanh lá, thay thế quyết định xanh dương ngay trước đó. Trên trang kết quả, chỉ phương án đã chọn được tô đỏ nếu sai/xanh lá nếu đúng; đúng sai đối chiếu riêng mỗi mệnh đề. Phương án chưa chọn/câu chưa chấm giữ trung tính. Trang đang làm bài giữ màu chọn xanh dương. Không đổi API/điểm, trạng thái partial và nhãn dự kiến/chính thức. [Files/validation](answer-selection-feedback-report.md).

## Màu Đúng theo xanh hệ thống — 2026-11-30

User confirm đổi trạng thái Đúng ở kết quả từ xanh lá sang xanh dương hệ thống. resultStateStyles.correct dùng blue-600 cho ô tracking/legend và blue-50/blue-700 cho counter/badge. Quyết định này thay thế màu xanh lá trong scope kết quả trước đó; giữ sai đỏ, sai một phần vàng, chưa chấm xám và không đổi phân loại điểm. [Files/validation](current-status.md#màu-đúng-xanh-hệ-thống--2026-11-30).

## Giao diện kết quả và tracking theo điểm — 2026-11-30

User confirm đồng bộ trang xem điểm/đáp án với giao diện hệ thống, thêm tracker số câu:0 điểm đỏ, đạt một phần vàng, đạt tối đa xanh lá; chưa có điểm xám. Không có dấu tích trong ô tracking. Giữ điểm backend làm nguồn sự thật, phân biệt đáp án dự kiến/chính thức, Loader/retry/history/polling. Dùng chung grid/viewport navigation với trang làm đề, nhóm heading theo loại và giữ số câu/anchor. Không đổi backend/API/schema/chấm điểm. [Files/validation](attempt-result-ui-report.md).

## Heading theo phần trên trang làm đề — 2026-11-30

User confirm nhóm câu hỏi theo loại dưới heading Phần 1. Nhiều lựa chọn, Phần 2. Đúng sai, Phần 3. Trả lời ngắn. Card ở trang làm đề không lặp nhãn loại; giữ hướng dẫn nhập/chọn, số câu liên tục và anchor tracking. PracticeQuestion thêm tùy chọn showType mặc định true để caller kết quả/moderator giữ tương thích. Không đổi API/backend/chấm điểm. [Files/validation](practice-section-headings-report.md).

## Dùng lại Loader khi chờ tạo đề và đáp án — 2026-11-30

User đã confirm dùng component Loader hiện có, không tạo loading component mới. Tạo đề, submit lấy/tạo đáp án và retry hoàn tất đáp án hiển thị Loader rõ ràng trong suốt request; giữ loading khi chờ điều hướng sau thành công. Ẩn thao tác cạnh tranh, chặn gửi trùng, lỗi trả lại UI để thử lại. Thông báo phản ánh xử lý tổng thể, không giả lập phần trăm hoặc khẳng định đang gọi AI ở mọi request. Không đổi backend/API/timeout hoặc business AI. [Files/validation](ai-loading-ui-report.md).

## Sinh đáp án thuộc module AI — 2026-11-30

User confirm refactor: chuyển provider/prompt/ảnh/executor sinh đáp án sang module ai, giao tiếp bằng GenerateAnswerRequestDTO/AIAnswerResponseDTO trong common/dto/ai. Practice giữ claim/idempotency/retry, kiểm nghiệp vụ đáp án/ảnh và chấm/lưu. Module AI không import practice. Giữ prompt, API/schema Mongo, timeout/usage/budget và submit đồng bộ; không mở rộng sửa client sinh câu hỏi hoặc dịch vụ khác. [Files/validation](ai-answer-module-refactor-report.md).

## Giao diện làm đề và tracking câu hỏi — 2026-11-29

User đã confirm: đồng bộ trang làm đề với style hệ thống, thêm tiến độ/bảng số câu và câu đang xem; nhiều lựa chọn nhấn cả nội dung để chọn, đúng/sai dùng hai ô radio thay dropdown. Tracking phân biệt chưa làm/làm một phần/hoàn thành; đúng/sai chỉ hoàn thành khi chọn đủ mệnh đề, chọn Sai vẫn được tính là đã chọn. Giữ submit đồng bộ, trạng thái khóa/retry và backend/quy tắc chấm hiện có; không thêm timer/lưu nháp. [Files và validation](practice-ui-implementation-report.md).

## Nội dung đáp án theo template và variables — 2026-11-29

User đã confirm thêm answer.content theo cùng ContentDTO {template,variables:{math,image}} của câu hỏi, dùng renderer/editor chung, đồng bộ AI/BE/FE và lưu trữ. Giữ metadata choice/statements/accepted/numericValue/tolerance/unit phục vụ chấm. Giữ đọc explanation chuỗi cũ để không mất lịch sử, không chạy migration DB thật. Ảnh giữ S3 key, ký URL khi trả DTO; moderator tải ảnh JPEG/PNG qua multipart cùng payload/revision. AI chỉ tái sử dụng ảnh trong snapshot câu hỏi/phương án, không sinh ảnh/key/URL mới. [Implementation, inventory và validation](answer-content-implementation-report.md).

## Submit đồng bộ đáp án và điểm — 2026-11-29

User đã confirm điều chỉnh đúng intent: người dùng làm bài → submit → backend lấy đáp án cùng phiên bản, gọi AI cho câu thiếu → chấm → trả đầy đủ đáp án/điểm rồi FE chuyển trang. Đáp án chưa duyệt vẫn hiển thị là dự kiến; đã duyệt là chính thức. Bỏ worker tạo đáp án ban đầu, giữ worker chấm lại. Chỉ đưa đáp án READY có nội dung vào danh sách moderator. Lưu snapshot trước AI; lỗi giữ bài, không cho điểm 0 giả, cho phép người dùng chủ động thử lại kể cả UNKNOWN; không tự retry provider. Giữ quyền/PLUS/owner/idempotency, không tạo đáp án khi xem trước. Quyết định này thay thế thiết kế submit202/worker tạo đáp án ở snapshot trước. [Implementation và validation](practice-synchronous-submit-report.md).

## Transaction ngắn khi sinh đề AI — 2026-11-29

User confirm sửa ranh giới transaction sau lỗi MongoDB 251/NoSuchTransaction ở saveQuestions. Chỉ cho phép prepare/chọn câu/gọi AI ngoài transaction; lưu câu AI + QuestionsReview + Exam trong một transaction ngắn, gửi Telegram sau commit và lỗi Telegram không làm mất đề. Không tăng lifetime server, không tự retry AI hoặc mở lại các edge case count/order/empty bank/index ngoài scope. Đây là ngoại lệ được duyệt cho ranh giới transaction của luồng sinh đề đang frozen/deferred. [Bằng chứng và validation](exam-generation-transaction-report.md).

## Làm đề PLUS và đáp án AI — 2026-11-29

Người dùng đã duyệt triển khai: giữ ROLE_TEACHER, chỉ PLUS còn hiệu lực bắt đầu/nộp bài; lịch sử đã nộp vẫn đọc được khi hết PLUS. Chỉ câu APPROVED và đề có đủ ba loại được làm. AI tạo đáp án khi nộp, không gọi khi xem trước; đáp án tách khỏi Questions, chờ moderator sửa/duyệt. Backend chấm theo đáp án dự kiến/chính thức, tự chấm lại bài chưa chính thức. Điểm ba phần là 3/4/3; đúng sai chia đều từng mệnh đề. Chỉ lưu câu trả lời lúc nộp, chưa có tự luận/ảnh bài làm/lưu nháp/timer. Bỏ chọn loại câu ở cấu hình, cố định ba loại và tối thiểu ba câu; đây là ngoại lệ đã duyệt cho phần cấu hình/allocation liên quan, không mở rộng sửa các edge case AI sinh đề cũ. Thêm timeout hữu hạn riêng cho AI tạo đáp án.

[Luồng, contract và validation](practice-implementation-report.md). Source có implementation không chứng nhận production hoặc độ chính xác đáp án AI.

## Phạm vi KLTN: bỏ hoàn tiền, tra cứu DB — 2026-11-19

User xác nhận gỡ toàn bộ flow hoàn tiền thay vì chỉ disable/ẩn UI, đồng thời chọn ADMIN chỉ tra cứu dữ liệu DB và bỏ Tra cứu VNPay. Quyết định này thay thế phần PLUS refund workflow ngày 2026-11-09 và scope ADMIN provider lookup liên quan. Giữ thanh toán nâng cấp PLUS, callback/IPN có xác minh chữ ký, phân quyền backend, dữ liệu giao dịch đã lưu và tra cứu nội bộ. Không coi việc bỏ hoàn tiền là sửa được lỗi99 của querydr. Không xóa dữ liệu DB thật hoặc tự khôi phục quyền lợi từ refund lịch sử. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md).

## Frontend origin cho Google/OTP qua proxy — 2026-11-18

User duyệt sửa lỗi redirect `https://localhost:3000` sau xác thực Google qua ngrok: frontend dùng biến server-only `FRONTEND_URL` làm origin cho redirect Google và kiểm origin mutation OTP; fallback request origin cho local khi chưa cấu hình. Không đổi API/schema/nghiệp vụ đăng nhập. Không mở rộng sang redirect của proxy hoặc các feature khác. [Implementation/validation](current-status.md#frontend-origin-cho-googleotp-qua-proxy--2026-11-18).

## Payment embedded VNPay - 2026-11-18

User confirmed the final design: VnpayTransactionDocument is embedded at PaymentOrderDocument.vnpayTransaction, with a corresponding separate VnpayTransactionEntity referenced by PaymentOrderEntity. This supersedes the intermediate two-collection design. Both VNPay types contain only transactionNo, responseCode, transactionStatus and lastVerifiedAt; no duplicate id. Keep ObjectId storage/Java String for userId, request-scoped IP, derived manualReview and AI coverage, and plusLegacyProtected. Java migration supports original flat orders and intermediate split records; no real database migration has run. [Report](payment-storage-refactor-report.md).

## Migration auth chỉ dùng Java — 2026-11-14

User đã confirm thay migration/test JS bằng Java. Migration chỉ chạy khi auth.migration.enabled=true (AUTH_MIGRATION_ENABLED, mặc định false), trước AuthIndexConfig. Giữ preflight trước ghi, normalization email, cleanup emailKey cũ, nâng LOCAL đã liên kết hợp lệ thành MIXED và tính idempotent. Không tự chạy migration trên DB thật trong phiên implement. Không thêm Node/mongosh hoặc dependency/framework migration vào backend. [Implementation/validation](auth-java-migration-implementation-report.md).

## Callback Google dưới /auth — 2026-11-14

User đã yêu cầu chuyển callback backend sang `/auth/login/oauth2/code/google`. YAML redirect template, OAuth processing baseUri, chain matcher và public path đồng bộ; endpoint bắt đầu Google và callback Next giữ nguyên. Không duy trì alias public cho callback cũ. Google Console/environment override phải dùng URL mới. [Implementation/validation](google-auth-implementation-report.md#callback-google-dưới-auth--2026-11-14).

## Email trực tiếp và MIXED — 2026-11-13

User yêu cầu chỉ dùng field email để kiểm tra tài khoản tồn tại và đã duyệt triển khai MIXED. Thay thế lựa chọn emailKey và giữ loginMethod LOCAL sau link của implementation trước: chuẩn hóa trực tiếp email, unique index email; Google lookup theo email, sub chỉ kiểm liên kết. LOCAL có password liên kết Google thành MIXED; GOOGLE-only không có khả năng LOCAL mới thì giữ GOOGLE. Không bổ sung thiết lập mật khẩu cho Google-only. [Implementation/validation](email-login-method-implementation-report.md).

## Đăng ký OTP và Google dành cho Giáo viên — 2026-11-13

User đã duyệt triển khai: mọi đăng ký mới LOCAL/GOOGLE phải OTP trước khi tạo Users/cấp JWT. OTP 6 chữ số, hạn 5 phút, 5 lần sai/mã; resend120 giây, tối đa5 lần gửi/email trong60 phút gần nhất, dùng chung mọi phương thức; phiên tạm30 phút. User mới ROLE_TEACHER/FREE/active, avatar S3 mặc định.

Google chỉ dành cho Giáo viên đang hoạt động. Cho phép liên kết LOCAL, giữ mật khẩu/dữ liệu/quyền lợi. Gmail/Workspace verified trùng tài khoản thì liên kết trực tiếp; email ngoài chưa liên kết phải OTP một lần. Tìm tài khoản bằng email đã chuẩn hóa; Google sub chỉ kiểm tra liên kết sau lookup email. LOCAL liên kết thành công chuyển MIXED, giữ mật khẩu; Google-only vẫn GOOGLE. Không đổi role/backfill ROLE_USER cũ. Quyết định này thay thế OUT_OF_SCOPE và giới hạn OAuth mục2/bảng quyết định cũ chỉ cho phạm vi này. Chuẩn hóa email/index phải hoàn tất trước rollout; không gộp/xóa user trùng. Backend/frontend triển khai đồng bộ vì register đổi sang202. [Implementation/validation](google-auth-implementation-report.md).

## Format ma trận đề theo mẫu — 2026-11-12

Bổ sung đã confirm: tên bài kiểm tra không xuất hiện trong nội dung DOCX, bỏ khỏi cả hai phần ma trận/đặc tả. Tên file tải xuống vẫn là `<tên đề>_ma trận đề.docx`; examName giữ trong payload để dùng cho filename, không render vào document.

User đã confirm style theo mẫu `docs/format_file_ma_tran_de.docx` cung cấp trong phiên triển khai (file không được lưu trong snapshot repo hiện tại), thay thế phần “style làm sau” của lần triển khai ban đầu. Hai bảng có header nhiều tầng, nhóm chương/bài, Arial 12, viền đen, trang Letter ngang, lề 1 inch. Gộp Vận dụng cao vào Vận dụng **chỉ khi xuất**; Nhận biết/Thông hiểu hiển thị Biết/Hiểu. Mọi câu có trọng số bằng nhau trên thang 10: N là tổng selectedCount của matrix, điểm nhóm = count×10/N, tỷ lệ = count×100/N; N=0 trả 0. Tính đủ độ chính xác, hiển thị tối đa 2 chữ số thập phân theo tiếng Việt. Không dùng tỷ trọng cố định 3/4/3 hoặc các số ví dụ không nhất quán trong mẫu. Không đổi API/schema/dữ liệu lưu.

Nguồn mẫu đã dùng để đối chiếu layout, không bị chỉnh sửa trong phiên. Source đối chiếu 2026-11-13 trên main `5baf5e1` đã gồm backend, backend tests, exporter và frontend qua PR #140–143; không chứng nhận deploy hoặc validation mới. [Chi tiết triển khai và giới hạn validation](matrix-export-implementation-report.md#cập-nhật-style-theo-mẫu).

## Xuất ma trận đề — 2026-11-12

User approved implementation: giáo viên xuất snapshot `matrix` và `matrixDetails` đã lưu trong Exam thành một DOCX gồm hai bảng cơ bản. Giữ thứ tự và dòng có selectedCount=0; không tính lại theo câu thực tế khi sinh thiếu. Style chi tiết làm sau. UI xem trước → Next → Java kiểm ROLE_TEACHER/owner → Express `/exporter/matrix` → binary về browser, tên `<tên đề>_ma trận đề.docx`. Đây là bổ sung trong kiến trúc export hiện tại; matrix generation/manual editing và các bug exporter cũ giữ phạm vi trước đó. Không đổi schema, không lưu file xuất.

Bằng chứng và validation: [báo cáo triển khai](matrix-export-implementation-report.md).

## PLUS refund workflow — 2026-11-09

User-approved implementation supersedes the earlier refund exclusion and read-only ADMIN payment scope **only for this workflow**. Teacher submits an owned paid order; ADMIN processes it under Quản lý giao dịch → Xử lý yêu cầu hoàn tiền. Full refund only, within 48 hours of stored paidAt (the local entitlement grant time), assessed at submission. A persisted teacher AI exam result after that grant disqualifies; moderator regeneration, bank-only selection and failed/rolled-back generation do not count.

Accepted pending requests hold new AI generation, including requests from stale authenticated PLUS principals; PLUS expiry continues without compensation. Teacher may cancel before provider processing. Legacy AI evidence is unknown, with a reason-required ADMIN exception; missing payment evidence, in-flight/unknown AI or unverifiable entitlement cannot be overridden. Deterministic ineligibility auto-rejects with a policy reason, never on GET. Provider/network uncertainty is not business ineligibility.

Refund status is separate from payment status. Verified completion removes only the refunded order's remaining entitlement, preserving other purchases. No partial refund, in-app notification inbox, time compensation, or automatic resend of an ambiguous refund. Notify via durable email and the teacher status page. Rollout keeps refund mutations disabled until indexes and sandbox validation are verified; AI tracking runs independently of that flag. Source rechecked 2026-11-10 on main `cbcb49a` requires explicit REFUND_ENABLED with no YAML fallback; this source fact does not certify runtime activation or change the rollout prerequisite. An ambiguous send/commit retains processing for reconciliation/manual investigation; this UI cannot force-mark a refund successful or force-clear unknown AI attempts.

Evidence: RefundUsecase (đã xóa), RefundAiService (đã xóa), RefundEntitlementService (đã xóa). Implementation/validation details: [refund report](refund-implementation-report.md). No real VNPay refund or production activation is certified.

> Cập nhật mới nhất 2026-11-10: phần hoàn tiền ở đầu tài liệu đối chiếu code đã merge vào main `cbcb49a`. Các snapshot theo ngày bên dưới giữ giá trị lịch sử, không chứng nhận deploy hoặc validation mới.

## Snapshot hiện tại — 2026-11-06

Đối chiếu source/config tại commit `abcde6e`. Đồng bộ implementation theo source mà không mở rộng business scope: ADMIN/users+AI, review AI và VNPay/PLUS đã có các phê duyệt ở các mục theo ngày. Bảng quyết định tại mục21 và payment tại mục17 được cập nhật tương ứng; các ràng buộc FROZEN/DEFERRED/OUT_OF_SCOPE/INVESTIGATE_ONLY không liên quan vẫn giữ.

Các mục có ngày cũ là bằng chứng lịch sử của từng lần triển khai; khi mâu thuẫn, dùng snapshot hiện tại và source được dẫn. Không suy ra production hoặc kiểm thử end-to-end đã đạt từ việc có code.

## Khu vực ADMIN hai tính năng — 2026-11-01

Người dùng xác nhận ADMIN chỉ có hai tính năng chính: Quản lý tài khoản người dùng và Quản lý AI. Triển khai trang `/admin/users` dùng API tài khoản đã có; menu ADMIN không ghép menu giáo viên. Sau đăng nhập hoặc vào `/`, ADMIN về `/admin/users`; `/admin` cũng redirect tới trang này. Thông tin cá nhân/đăng xuất giữ trong menu tài khoản, ẩn Thanh toán cho ADMIN.

Danh sách/tìm kiếm, đổi vai trò giáo viên↔kiểm duyệt viên, khóa/mở khóa/xóa dùng contract và quyền backend hiện có. Không bổ sung tạo tài khoản, cấp ADMIN từ UI, thay đổi quyền backend hoặc chính sách truy cập trực tiếp các route giáo viên. UI chặn thao tác lên bản thân/ADMIN khác và yêu cầu xác nhận mutation. [Điều hướng role](../frontend/presentation/utils/roleNavigation.ts), [hook](../frontend/presentation/hooks/Admin/useAdminUsers.ts), [validation](current-status.md#khu-vực-admin-hai-tính-năng--2026-11-01).


## Quản lý usage/budget AI — 2026-11-01

Người dùng đã duyệt dashboard ROLE_ADMIN và kiểm soát chi phí/quota DeepSeek. Quyết định này thay thế DEFERRED ở mục 8 chỉ cho usage, dashboard, budget và cost control; không mở lại timeout/retry hoặc edge cases sinh đề.

- Admin đặt budget USD và/hoặc tổng token theo tháng Việt Nam, dùng chung mọi model và cả sinh đề/sinh lại. Chưa cấu hình hoặc giá trị null thì giới hạn tương ứng chưa bật; không tự đặt budget mặc định. Cấu hình áp dụng ngay và tiếp tục qua tháng mới; sửa có revision chống ghi đè.
- Cảnh báo >=80%, chặn lần gọi mới >=100% của một giới hạn; request đang chạy không bị hủy. Chấp nhận vượt hạn mức do request cuối hoặc đồng thời, không giữ chỗ quota.
- Số dư từ API DeepSeek; usage từ phản hồi từng lần gọi của ứng dụng, chỉ có lịch sử sau triển khai. Chi phí **ước tính theo giá cao điểm USD**, tách cache hit/miss/output, snapshot giá từng request; không coi là hóa đơn hoặc tổng sử dụng toàn tài khoản.
- Số dư lỗi dùng snapshot gần nhất và vẫn kiểm tra DB nội bộ. Số dư hết được xác nhận thì chặn; snapshot stale không chặn theo số dư. Không quy đổi CNY/USD. Không tự retry AI.
- Ghi STARTED trước gọi, hoàn tất usage trước parse câu hỏi, persistence độc lập transaction câu hỏi. Thiếu usage/timeout/ghi hoàn tất thất bại phải hiển thị unknown; không suy ra phí thực bằng 0. DB không thể kiểm tra/ghi STARTED thì chặn trước provider.

Bằng chứng: [AiUsageService](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiUsageService.java), [AiManagementUsecase](../backend/src/main/java/com/wedu/exam_creation/ai/usecase/AiManagementUsecase.java), [trạng thái/validation](current-status.md#quản-lý-usagebudget-ai--2026-11-01).

## Kiểm duyệt câu hỏi AI — 2026-10-31

Người dùng đã duyệt triển khai workflow câu hỏi, thay thế giới hạn read-only/approve-regenerate ngoài scope của các snapshot 26–29/10 cho phần này. ROLE_MODERATOR duyệt bản gốc hoặc bản sinh lại mới nhất. Lần từ chối thành công 1–4 sinh một bản mới để con người kiểm tra; lần 5 không gọi AI, chuyển câu gốc sang `NEEDS_CONSIDERATION`. Lỗi AI/dữ liệu không hợp lệ không mất lượt. Giữ nội dung Questions cho đến khi duyệt, giữ ID/metadata/createdAt khi thay nội dung. Kết thúc bằng duyệt hoặc cân nhắc đều xóa QuestionsReview và lịch sử. Editor sửa bản mới nhất khi có bản sinh lại. Giữ cách chọn câu, dùng câu và hiển thị đề hiện tại; không thêm audit, backfill, hàng đợi hoặc khóa phân tán. AI retry/timeout của luồng sinh đề vẫn giữ phạm vi cũ.

Chấp nhận hai request đồng thời có thể cùng gọi AI; conditional writes và Mongo transaction chỉ cho một kết quả được ghi/tính lượt. [Usecase](../backend/src/main/java/com/wedu/exam_creation/moderator/usecase/ReviewPendingQuestionUsecase.java), [contract](api-reference.md#kiểm-duyệt-câu-hỏi-ai--2026-10-31), [validation](current-status.md#kiểm-duyệt-câu-hỏi-ai--2026-10-31).


## Chỉnh sửa câu hỏi, công thức và ảnh — 2026-10-29

Người dùng đã duyệt triển khai editor và lưu thật cho câu PENDING_REVIEW. Template giữ `<math_N>`/`<img_N>`; mỗi key duy nhất có input riêng trong câu hỏi hoặc từng phương án. Công thức nhập LaTeX; ảnh có mô tả AI và upload JPEG/PNG. Chỉ khi Lưu mới upload và thay mô tả bằng S3 object key; mô tả không được lưu riêng. Không đổi số phương án/metadata, không tự duyệt, regenerate, snapshot/audit hoặc sửa importer/exam generation. API PATCH là ngoại lệ bổ sung so với phạm vi read-only 2026-10-27; approve/regenerate vẫn ngoài scope. Repository chỉ nhận/trả entity hoặc scalar, usecase map DTO; class Lombok, không record. [Contract](api-reference.md), [trạng thái](current-status.md).

## Danh sách câu hỏi chờ duyệt — 2026-10-27

Phạm vi người dùng đã duyệt: API chỉ đọc danh sách Questions.status=PENDING_REVIEW, cố định 10 câu/trang, tìm kiếm/lọc trước phân trang và nối frontend thay dữ liệu mẫu. ROLE_MODERATOR, chưa triển khai write API duyệt/sửa/từ chối/regenerate. Không sửa schema/index hoặc khả năng dùng câu AI trong đề. Đây là ngoại lệ bổ sung API đọc so với quyết định 2026-10-26; các phần approve/reject/regenerate/audit/backfill vẫn ngoài scope. [Contract](api-reference.md), [implementation/validation](current-status.md).

## Collection câu hỏi cần duyệt — 2026-10-26

Module questionReview dùng model riêng cho toàn bộ snapshot: RegeneratedQuestionEntity/RegeneratedQuestionDocument, ContentRegeneratedEntity/ContentDocument, VariablesRegeneratedEntity/VariablesDocument. Không import entity/document/mapper từ question. QuestionReviewMapper tự map các kiểu nội bộ. Giữ collection QuestionsReview theo source hiện tại, cùng _id với câu gốc và regeneratedQuestions rỗng khi tạo. Giữ service → usecase → repository và transaction tại QuestionService; không thêm API, regenerate, approve/reject hoặc backfill.

Bằng chứng: [QuestionReviewDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/QuestionReviewDocument.java), [RegeneratedQuestionEntity](../backend/src/main/java/com/wedu/exam_creation/questionReview/domain/entity/RegeneratedQuestionEntity.java), [RegeneratedQuestionDocument](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/document/RegeneratedQuestionDocument.java), [QuestionReviewMapper](../backend/src/main/java/com/wedu/exam_creation/questionReview/infrastructure/mapper/QuestionReviewMapper.java).

## Trạng thái câu hỏi — 2026-10-26

Phạm vi được duyệt 2026-10-26: thêm String status vào QuestionDocument/QuestionEntity. Parse = APPROVED, AI = PENDING_REVIEW; không tạo QuestionStatus.java. Giữ việc dùng ngay và chọn lại câu AI trong đề; không lọc status. Legacy thiếu field là null, không backfill vì chưa xác định nguồn. Đây là ngoại lệ chỉ cho trạng thái ban đầu; workflow duyệt đầy đủ, REJECTED, audit và regenerate vẫn ngoài scope.

Bằng chứng: [QuestionService](../backend/src/main/java/com/wedu/exam_creation/question/usecase/QuestionService.java), [QuestionDocument](../backend/src/main/java/com/wedu/exam_creation/question/infrastructure/document/QuestionDocument.java).

Tài liệu này ghi lại các quyết định phát triển hiện hành của dự án WEdu.

Mục đích của file là phân biệt giữa:

- vấn đề kỹ thuật đã được phát hiện;
- vấn đề được phép sửa ở thời điểm hiện tại;
- công việc đã lên kế hoạch nhưng chưa triển khai;
- công việc tạm hoãn để chờ thêm dữ liệu hoặc tính năng phụ thuộc;
- phần nằm ngoài phạm vi phát triển hiện tại.

Tài liệu này **không mô tả implementation hiện tại**. Để xem trạng thái source, đọc `current-status.md`, `architecture.md`, `business-flows.md` và các tài liệu kỹ thuật liên quan.

Nếu một vấn đề được ghi nhận trong các tài liệu kỹ thuật nhưng tài liệu này đánh dấu `DEFERRED`, `FROZEN`, `OUT_OF_SCOPE` hoặc `INVESTIGATE_ONLY`, không tự sửa vấn đề đó nếu task hiện tại không yêu cầu rõ ràng.

---

## Snapshot implementation đối chiếu 2026-10-24

Bổ sung phạm vi đã được duyệt 2026-10-25: chỉ triển khai chống ghi đè khi upload DOCX. Giữ tên chuẩn hóa nếu còn trống; nếu trùng trong cùng thư mục thì chọn hậu tố `(1)`, `(2)`… nhỏ nhất còn trống trước `.docx`, kể cả upload đồng thời. `S3Service.updateDocumentFile` dùng conditional PUT và trả key thực tế; không thay schema hoặc triển khai Approve/Reject trong thay đổi này. [Luồng](business-flows.md#5-upload-docx-danh-sách-file-và-kiểm-duyệt), [validation](current-status.md).

Bổ sung phạm vi theo yêu cầu 2026-10-25: moderator được xóa từng tệp trong `question-files/` sau xác nhận ở UI; API dùng S3 DeleteObject và danh sách refetch tại chỗ. Không mở rộng thành approve/reject, audit/submission hoặc purge version history; trạng thái PLANNED của workflow kiểm duyệt vẫn giữ nguyên. [Contract triển khai](api-reference.md), [validation](current-status.md).

Đây là ghi nhận **implementation** từ working tree (gồm staged/unstaged/untracked), không tự thay đổi các quyết định PLANNED/FROZEN/DEFERRED bên dưới hoặc xác nhận nghiệm thu.

- DOCX upload backend đã có `updateDocumentFile` 50 MiB, kiểm extension/ZIP entries, key dưới question-files; image uploader tách riêng. Frontend còn nhãn 25 MB và response type boolean lệch string key. [StorageController](../backend/src/main/java/com/wedu/exam_creation/storage/controller/StorageController.java), [S3Service](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java), [StorageService](../frontend/presentation/services/StorageService.ts).
- Moderator list/download đã có API, S3 pagination, Next route và files UI. Review/question-bank là placeholders; chưa submission/approve/reject state. [ModeratorController](../backend/src/main/java/com/wedu/exam_creation/moderator/controller/ModeratorController.java), [files page](../frontend/app/(site)/moderator/question-files/page.tsx).
- Parse contract đã đồng bộ string[] xuyên frontend/backend. Avatar adapter/cache vẫn còn lỗi đã ghi ở current-status; không tự sửa trong task tài liệu.
- Chỉ áp dụng môn Vật lý, importer/matrix/export architecture frozen, AI retry/cost và session policy deferred như quyết định hiện có. Không dùng số lượng source mới để tự đóng feature hoặc mở scope.
## 1. Trạng thái quyết định

Các trạng thái được sử dụng:

| Trạng thái               | Ý nghĩa                                                                                              |
| ------------------------ | ---------------------------------------------------------------------------------------------------- |
| `FIX_ALLOWED`            | Đã xác định là vấn đề có thể sửa khi task liên quan được giao.                                       |
| `PLANNED`                | Tính năng/thay đổi đã nằm trong kế hoạch nhưng chưa triển khai.                                      |
| `DEFERRED`               | Đã biết vấn đề nhưng chủ động hoãn xử lý.                                                            |
| `FROZEN`                 | Luồng hiện tại được giữ nguyên; không refactor hoặc thay đổi nếu không có yêu cầu trực tiếp.         |
| `OUT_OF_SCOPE`           | Không thuộc phạm vi phát triển hiện tại.                                                             |
| `INVESTIGATE_ONLY`       | Được phép kiểm tra, test và thu thập bằng chứng nhưng chưa được thay đổi implementation/schema/data. |
| `ACCEPTED_CURRENT_SCOPE` | Hạn chế đã biết nhưng được chấp nhận trong phạm vi hiện tại.                                         |

Một technical issue xuất hiện trong `current-status.md` **không đồng nghĩa với việc phải sửa ngay**.

---

# 2. Google OAuth2

**Trạng thái: `OUT_OF_SCOPE`**

Google OAuth2 chưa nằm trong phạm vi phát triển hiện tại.

Code OAuth2 hiện có chỉ được giữ lại để project có thể build, khởi động và chạy mà không phát sinh lỗi do configuration hoặc dependency.

Các inconsistency hiện đã biết gồm:

- `ROLE_USER` khác với local `ROLE_TEACHER`;
- account type chưa đồng nhất;
- cookie/token flow khác local authentication;
- refresh-token metadata chưa đồng nhất;
- redirect/configuration còn hard-coded hoặc chưa hoàn thiện.

Các vấn đề trên không phải task cần xử lý ở thời điểm hiện tại.

### Quy tắc

Không tự:

- refactor OAuth2;
- đồng bộ OAuth2 với local JWT;
- đổi role OAuth2;
- triển khai account linking;
- bổ sung refresh-token lifecycle cho OAuth2;
- thay đổi OAuth2 success handler;
- thay đổi OAuth2 cookie contract;

trừ khi task hiện tại yêu cầu rõ ràng.

Local email/password authentication là authentication flow chính trong phạm vi hiện tại.

---

# 3. DOCX Import và Pandoc

**Trạng thái: `FROZEN`**

Luồng import DOCX/Pandoc hiện tại đã đáp ứng phạm vi phát triển hiện tại và không được ưu tiên refactor.

Các hạn chế đã biết như:

- chapter merge theo chapter name;
- Mongo transaction không rollback media đã upload lên S3;
- parser/bankStats có các điểm cần kiểm chứng;
- runtime Pandoc/workspace có thể cần cấu hình thêm khi deploy;

vẫn được giữ trong technical documentation.

### Quyết định về chapter

WEdu hiện tại chỉ áp dụng cho **môn Vật lý**.

Do đó nguy cơ hai môn khác nhau có chapter cùng tên chưa phải vấn đề cần xử lý trong phạm vi hiện tại.

**Trạng thái vấn đề chapter merge: `ACCEPTED_CURRENT_SCOPE`.**

Khi WEdu mở rộng sang nhiều môn học, cần thiết kế lại identity/query của chapter để tránh merge chapter giữa các môn.

### Quy tắc

Không tự refactor:

- `PandocConverter`;
- `ImporterService`;
- chapter merge strategy;
- parser heading convention;
- question placeholder convention;
- S3 media extraction flow;

nếu task hiện tại không trực tiếp yêu cầu.

---

# 4. Upload DOCX vào Question Bank

**Trạng thái: `PLANNED`**

Ghi nhận lịch sử trước snapshot 24/10: luồng upload question-bank có mismatch:

- UI cho phép DOCX;
- UI thể hiện giới hạn khoảng 25 MB;
- tại snapshot cũ, backend upload validation thiên về JPEG/PNG và giới hạn nhỏ hơn.

Backend hiện đã tách validation DOCX 50 MiB theo snapshot trên; frontend hiện trả string S3 key và hiển thị50 MB; các mismatch của snapshot trước không còn dùng để đánh giá contract hiện tại. Quyết định PLANNED được giữ nguyên cho phạm vi chưa hoàn tất, không tự xác nhận feature đã nghiệm thu.

### Phạm vi khi sửa

Task upload DOCX được phép thay đổi:

- MIME validation;
- file extension validation;
- file-size validation;
- multipart configuration nếu cần;
- frontend/backend contract liên quan trực tiếp đến upload.

### Không mở rộng task

Việc sửa upload DOCX không đồng nghĩa được phép refactor:

- Pandoc parser;
- moderator workflow;
- chapter merge;
- question persistence;
- AI generation.

---

# 5. File Submission và Moderator Review

**Trạng thái: `ACCEPTED_CURRENT_SCOPE` cho kiểm duyệt tệp chỉ dùng S3 — được duyệt 2026-10-25.**

- Tệp trong `question-files/` là hàng chờ; không thêm submission/database, receipt S3 hoặc audit.
- Duyệt bản gốc hoặc DOCX chỉnh sửa bằng `ModeratorUsecase.parseDocument`, subject từ key gốc; import thành công rồi xóa tệp gốc, không lưu bản chỉnh sửa lâu dài.
- Từ chối bắt buộc lý do, email từ basename, xóa S3 rồi gửi email một lần. Email lỗi chỉ ghi log an toàn, vẫn thành công; không Telegram hoặc retry.
- Chấp nhận không chống xử lý trùng xuyên moderator/restart/mất phản hồi. Import thành công nhưng xóa lỗi chỉ retry xóa trong phiên UI hiện tại; tải lại trang mất trạng thái cục bộ.
- Giữ importer/Pandoc frozen, không mở rộng sang kiểm duyệt câu AI hoặc persisted audit.

Quyết định này thay thế PLANNED trước đây cho thao tác kiểm duyệt tệp. Các snapshot upload/list phía trên mô tả giai đoạn trước feature này. [Implementation/validation](current-status.md#kiểm-duyệt-tệp-s3--2026-10-25), [API](api-reference.md#duyệttừ-chối-tệp--2026-10-25).

# 6. AI Question Moderation

**Trạng thái: phạm vi kiểm duyệt đã duyệt 2026-10-31; xem mục cập nhật kiểm duyệt ở đầu file.**

Các câu hỏi thiết kế dưới đây là lịch sử trước phê duyệt; không phủ nhận workflow đang có source hoặc mở thêm phạm vi audit/quyền sử dụng câu hỏi.

AI-generated question hiện chưa có moderation state hoàn chỉnh.

Các question do AI sinh hiện được persistence theo model question hiện có và Telegram notification không được coi là persisted review state.

Moderation sẽ được triển khai cùng tính năng kiểm duyệt câu hỏi dành cho `MODERATOR`.

State machine dự kiến cần được thiết kế trước khi implementation, ví dụ:

```text
PENDING_REVIEW
      ↓
Moderator review
   ↙       ↘
APPROVED   REJECTED
```

Đây là hướng thiết kế workflow đầy đủ; schema hiện chỉ lưu trạng thái ban đầu theo cập nhật 2026-10-26 ở đầu tài liệu.

### Quyết định còn phải chốt trước implementation

Cần xác định rõ:

- câu AI `PENDING_REVIEW` có được sử dụng ngay trong đề hay không;
- câu `REJECTED` có bị xóa hay giữ audit;
- AI có tự regenerate khi bị reject hay không;
- số lần regenerate tối đa;
- ai có quyền approve/reject;
- metadata/audit nào phải lưu.

Không tự tạo schema hoặc workflow trước khi các quyết định trên được chốt.

---

# 7. AI Response Validation và Retry

**Trạng thái: `DEFERRED`**

Source hiện tại có các assumption về:

- tổng số câu AI trả về;
- thứ tự câu trả về;
- chia kết quả bằng cursor/subList;
- metadata của từng nhóm;
- errors ban đầu sau khi AI đã bù câu.

Không triển khai validation/retry architecture ở thời điểm hiện tại.

Phần này sẽ được xử lý sau khi AI moderation workflow được thiết kế vì validation, rejection và regeneration có liên quan trực tiếp với nhau.

Không tự:

- thêm retry loop;
- regenerate question;
- thay đổi error reconciliation;
- thay đổi grouping algorithm;

nếu task hiện tại không yêu cầu.

---

# 8. AI Timeout và Cost

**Trạng thái: `DEFERRED`**

Chưa quyết định timeout cuối cùng hoặc cost/quota mechanism cho DeepSeek.

Configuration có thể chứa timeout nhưng việc configuration đó có thực sự được HTTP client sử dụng phải được xem là technical finding riêng.

### Kế hoạch

Trước khi quyết định:

- chạy các test case phức tạp;
- thu thập latency;
- thu thập token usage nếu API cung cấp;
- quan sát failure/timeout;
- quan sát retry requirement;
- đánh giá chi phí thực tế.

Sau khi có dữ liệu mới quyết định:

- timeout;
- retry policy;
- request limit;
- quota;
- cost limit;
- monitoring/dashboard.

Không tự implement dashboard hoặc cost-control mechanism trước bước đánh giá này.

---

# 9. Question MongoDB Unique Index

**Trạng thái: `INVESTIGATE_ONLY`**

Source hiện tại khai báo compound unique index liên quan:

```text
(chapterId, lessonId)
```

Nếu index này thực sự tồn tại trong MongoDB, nó có thể ngăn nhiều question thuộc cùng một lesson.

Business requirement của WEdu cho phép một lesson chứa nhiều question.

Tuy nhiên trạng thái index thực tế trong database và Mongo auto-index creation chưa được xác minh.

### Được phép

- kiểm tra annotation;
- kiểm tra Mongo configuration;
- kiểm tra index thực tế trong database;
- kiểm tra query pattern;
- đánh giá index phù hợp;
- viết báo cáo/recommendation.

### Chưa được phép

Không tự:

- drop index;
- migrate index;
- thay `unique=true`;
- tạo replacement index;
- chạy migration dữ liệu;

nếu task hiện tại chưa yêu cầu rõ ràng.

Nếu sau khi kiểm tra xác nhận unique index tồn tại và gây conflict với business requirement, đề xuất migration trước khi thực hiện.

---

# 10. Matrix Generation

**Trạng thái hiện tại: `FROZEN`**

Matrix generate tự động theo thuật toán phân bổ lệnh hỏi đã duyệt ngày 2026-12-21 (xem mục đầu tài liệu).

Tỷ lệ hiện tại được xem là authoritative behavior của hệ thống trong phạm vi hiện tại.

Người dùng chưa được phép chỉnh thủ công số lượng trong matrix.

Việc frontend có state/input liên quan đến chỉnh count không có nghĩa manual matrix editing đã được hỗ trợ đầy đủ.

### Manual Matrix Editing

**Trạng thái: `DEFERRED`**

Tính năng cho phép teacher chỉnh số lượng câu sau khi generate matrix sẽ được phát triển sau.

Khi triển khai cần thiết kế:

- validation tổng số câu;
- validation tỷ lệ;
- persistence;
- regeneration matrix details;
- inventory availability;
- behavior khi quay lại step trước;
- behavior khi reload.

Không tự thêm persistence cho manual matrix editing trong các task khác.

---

# 11. Exam Generation khi thiếu câu

**Trạng thái: `FROZEN` cho đến khi AI moderation được thiết kế**

Current implementation có thể:

1. tìm question phù hợp từ bank;
2. ghi nhận phần thiếu;
3. với PLUS account, gọi AI để bổ sung;
4. persistence AI questions;
5. sử dụng các question ID được sinh trong exam.

Một số edge case đã được ghi nhận:

- bank hoàn toàn rỗng có thể fail trước AI branch;
- errors ban đầu có thể vẫn còn sau khi AI đã bù;
- AI response count/order chưa được validate đầy đủ.

Các vấn đề này chưa được tự động sửa vì behavior cuối cùng phụ thuộc AI moderation workflow.

---

# 12. DOCX Export

**Trạng thái: `FROZEN` mặc định**

Luồng export hiện tại:

```text
Frontend
    ↓
Spring Boot
    ↓
Express exporter
    ↓
Spring Boot
    ↓
Client
```

được giữ nguyên.

Không refactor kiến trúc export nếu task không yêu cầu.

Các bug cụ thể đã được ghi nhận như:

- `<image_` và `<img_>` mismatch;
- missing image cache có thể gây lỗi;
- build/start output của exporter cần kiểm chứng.

Các bug này có thể được xử lý khi có task bug-fix riêng.

Không dùng bug-fix exporter làm lý do thay đổi toàn bộ exporter architecture hoặc chuyển DOCX generation sang Spring Boot.

---

# 13. Authentication và Session

Local JWT authentication là authentication flow chính.

Access token target TTL hiện tại:

```text
5 minutes
```

Refresh token:

```text
7 days
```

Access token và refresh token được quản lý thông qua HttpOnly cookie ở frontend/Next flow.

### Known inconsistency

Backend cookie configuration có thể còn giá trị access cookie 15 phút trong khi JWT/Next flow sử dụng 5 phút.

**Trạng thái: `FIX_ALLOWED`.**

Khi task auth bug-fix được giao, được phép đồng bộ cookie lifetime với JWT lifetime.

### Logout

Access JWT hiện không có blacklist và có thể tiếp tục hợp lệ cho đến khi hết TTL.

Với access-token TTL ngắn, đây chưa được xem là blocker trong phạm vi hiện tại.

Không tự triển khai access-token blacklist.

---

# 14. Password Reset và Session Revocation

Reset password hiện chưa chắc chắn thu hồi toàn bộ refresh sessions và token consume chưa được chứng minh atomic trong concurrent requests.

**Trạng thái: `DEFERRED` cho thay đổi nghiệp vụ session revocation.**

Trước khi thay đổi cần quyết định:

> Reset password có bắt buộc logout tất cả thiết bị/session đang đăng nhập hay không?

Không tự thay đổi session revocation policy nếu chưa có quyết định nghiệp vụ.

Security bug độc lập có thể được sửa nếu task yêu cầu và không thay đổi policy trên.

---

# 15. Frontend/Backend Contract Bugs

Các mismatch đã được technical documentation ghi nhận có thể được xử lý trong bug-fixing phase.

**Trạng thái: `FIX_ALLOWED` sau khi xác minh runtime/source.**

Bao gồm:

- moderator parse frontend `boolean` vs backend `List<String>`;
- frontend `isActived` vs backend `isActive`;
- React Query profile cache key mismatch;
- legacy `/api/auth/me` vs `/api/user/me`;
- chapter frontend type vs backend `bankStats`.

### Quy tắc

Trước khi sửa:

1. đọc cả frontend và backend contract;
2. kiểm tra call site;
3. xác minh runtime behavior nếu có thể;
4. chọn một canonical contract;
5. sửa tất cả affected types/adapters/call sites;
6. không thay backend API chỉ để khớp một TypeScript type sai.

---

# 16. Logging dữ liệu nhạy cảm

**Trạng thái: `FIX_ALLOWED`**

Không log:

- password;
- reset-password payload;
- JWT;
- refresh token;
- API key;
- credentials;
- presigned URL đầy đủ nếu chứa credential/query signature.

Các logging statement vi phạm nguyên tắc trên có thể được loại bỏ trong bug-fixing task mà không cần thay đổi business behavior.

---

# 17. Payment và PLUS

**Trạng thái: đã duyệt và có implementation trong source; vận hành chưa được chứng nhận.**

- Chỉ ROLE_TEACHER mua một gói 20.000 VND/30 ngày, cộng từ max(now,hạn hiện tại), không tự trừ tiền và không thêm quota.
- Đơn mới5 phút; random64hex reference, hash idempotency riêng/unique sparse index, giữ đơn legacy và expiry đã lưu khi retry.
- Backend kiểm IPN/querydr hoặc signed Return qua API teacher/owner trước khi ghi kết quả, cấp PLUS và enqueue email trong cùng Mongo transaction. URL00 của browser tự nó không cấp quyền.
- Success hợp lệ đến muộn được xử lý, callback lặp không grant lần hai; querydr chưa xác thực trả503, không suy ra thành công. Return receipt chỉ giữ trong memory của tab, IPN phải đăng ký với VNPay riêng.
- PLUS có hạn đọc thành FREE khi hết hạn; PLUS legacy/null được giữ. Không invoice thuế/refund tự động hoặc khôi phục đơn đã xóa chỉ từ mã giao dịch.

[PaymentUsecase](../backend/src/main/java/com/wedu/exam_creation/payment/usecase/PaymentUsecase.java), [usePayment](../frontend/presentation/hooks/Payment/usePayment.ts), [API](api-reference.md). Giới hạn sandbox/runtime xem [current-status](current-status.md).

---

# 18. Phân biệt technical finding và development task

Các tài liệu:

```text
architecture.md
business-flows.md
current-status.md
database-schema.md
module-map.md
api-reference.md
source-catalog.md
tech-stack.md
```

có thể ghi nhận vấn đề kỹ thuật.

Việc một vấn đề xuất hiện trong các tài liệu trên **không có nghĩa vấn đề đó được phép sửa ngay**.

Ví dụ:

```text
current-status:
"OAuth contract mismatch"

development-decisions:
OUT_OF_SCOPE
```

Kết luận:

```text
Không sửa OAuth.
```

Tương tự:

```text
current-status:
"Question unique chapter+lesson"

development-decisions:
INVESTIGATE_ONLY
```

Kết luận:

```text
Có thể kiểm tra index.
Không được thay index.
```

---

# 19. Quy tắc khi thực hiện task

Trước khi implement hoặc bug-fix:

1. Đọc `development-decisions.md`.
2. Đọc `current-status.md`.
3. Đọc `module-map.md`.
4. Đọc tài liệu chuyên biệt theo hướng dẫn trong `AGENTS.md`.
5. Đọc source hiện tại liên quan trực tiếp đến task.
6. Xác định phạm vi thay đổi.
7. Kiểm tra task có đụng `FROZEN`, `DEFERRED`, `OUT_OF_SCOPE` hoặc `INVESTIGATE_ONLY` hay không.
8. Nếu có, không mở rộng phạm vi nếu người dùng chưa yêu cầu rõ ràng.

Không dùng một bug nhỏ làm lý do thực hiện refactor diện rộng.

---

# 20. Thứ tự ưu tiên khi thông tin xung đột

Khi xác định **business intent/phạm vi phát triển**, ưu tiên yêu cầu người dùng → development-decisions → AGENTS → business-flows. Source không tự mở lại quyết định FROZEN/DEFERRED/OUT_OF_SCOPE/INVESTIGATE_ONLY.

Khi xác định **implementation hiện tại**, ưu tiên source/config → current-status → architecture → module-map → inventory/reference. Khi docs lệch source: đối chiếu bằng chứng, cập nhật tài liệu theo phạm vi task và giữ nguyên business decision nếu người dùng chưa đổi. [AGENTS.md](../AGENTS.md) quy định workflow phê duyệt và commit.

---

# 21. Snapshot quyết định hiện tại

| Area                                 | Decision                                  |
| ------------------------------------ | ----------------------------------------- |
| Local authentication                 | Current primary flow                      |
| Google OAuth2                        | `OUT_OF_SCOPE`                            |
| DOCX/Pandoc importer                 | `FROZEN`                                  |
| Multi-subject chapter isolation      | `ACCEPTED_CURRENT_SCOPE` / future scaling |
| DOCX upload validation | Source có DOCX 50 MiB/string S3 key; phạm vi mở rộng còn `PLANNED`, không tự mở lại |
| File moderation | `ACCEPTED_CURRENT_SCOPE`: S3 approve/reject đã duyệt 2026-10-25, không persisted submission/audit |
| AI question moderation | Đã duyệt 2026-10-31: editor/approve/reject/regenerate, tối đa5 lượt và revision guards |
| AI validation/retry                  | `DEFERRED`                                |
| AI timeout/cost policy | Generation timeout/retry vẫn `DEFERRED`; usage/budget/cost tracking đã duyệt 2026-11-01 |
| Question unique Mongo index          | `INVESTIGATE_ONLY`                        |
| Automatic matrix generation          | `FROZEN`                                  |
| Manual matrix editing                | `DEFERRED`                                |
| Exam/AI edge-case changes            | `DEFERRED` until moderation design        |
| DOCX exporter architecture           | `FROZEN`                                  |
| Specific exporter bugs               | `FIX_ALLOWED` when assigned               |
| JWT/cookie TTL mismatch              | `FIX_ALLOWED`                             |
| Password-reset session policy        | `DEFERRED`                                |
| Frontend/backend contract mismatches | `FIX_ALLOWED` after verification          |
| Sensitive logging                    | `FIX_ALLOWED`                             |
| Payment/PLUS provisioning | Đã duyệt: teacher 20.000đ/30 ngày, đơn5 phút, IPN/querydr/signed Return xác thực, outbox; runtime chưa chứng nhận |

---

## 22. Cập nhật tài liệu này

Cập nhật `development-decisions.md` khi:

- chủ dự án chốt một business rule;
- một deferred feature được đưa vào development;
- phạm vi dự án thay đổi;
- một phần frozen được mở lại;
- một investigation được chấp thuận triển khai;
- một feature chuyển từ planned sang implementation.

Không tự chuyển trạng thái chỉ vì code đã được thay đổi ngoài tài liệu.

Khi một decision thay đổi implementation, cập nhật đồng thời các tài liệu liên quan theo `AGENTS.md`.

## Backend payment / PLUS — 2026-11-05

Approved scope: ROLE_TEACHER buys PLUS for 20,000 VND/30 days, additive from max(now,current expiry), no recurring charge. New payment orders expire in 5 minutes; retries preserve stored expiry. New references are random 64 lowercase hex; idempotencyKeyHash is stored separately with a unique sparse index. Legacy references and PLUS without expiry remain compatible.

Only backend-verified IPN, querydr or signed Return receipts may update payment and grant entitlement. The approved Return endpoint requires JWT/teacher/ownership and checks signature, merchant, reference, amount and result before using the same transaction/outbox as IPN. Browser status alone is not evidence. No refund, tax invoice, backfill or payment admin UI. Deleted orders are not reconstructed as paid. Querydr unavailability returns 503/Retry-After 30 without granting access. Evidence: [PaymentUsecase](../backend/src/main/java/com/wedu/exam_creation/payment/usecase/PaymentUsecase.java).

## Frontend payment / PLUS — 2026-11-06

Approved scope: teacher upgrade page at /me/bill with the shared navbar, a single20k VND/30day plan, and VNPay checkout in a separate tab. Backend decides availability, payment state and PLUS entitlement. New orders use the backend-provided5min expiry; frontend never extends it or grants access from a browser status code.

Retain idempotency keys across retry/reload, open the payment tab synchronously, and preserve the original page for tracking. An owned-order404 permits only an explicit new purchase with a fresh key while retaining the old reference for reconciliation. Signed Return pairs go to authenticated backend validation and stay in tab memory only. Forward public GET IPN at the exact callback path; keep all other payment APIs protected. Matching backend payment endpoints are already available in main through PR #131; this frontend commit adds the UI and BFF on that updated base. [Hook](../frontend/presentation/hooks/Payment/usePayment.ts).

## ADMIN transaction lookup — 2026-11-08

Approved by the user: add Quản lý giao dịch → Tra cứu giao dịch for ROLE_ADMIN. This supersedes the earlier two-feature ADMIN navigation restriction and the payment-admin-UI exclusion only for read-only lookup.

Search existing PaymentOrders by exact order ID/transactionNo or case-insensitive literal email substring; combine with stored status and Vietnam creation dates, 10 rows/page. Select one order to call VNPay querydr. Never update order/lastVerifiedAt, grant PLUS or enqueue email from this feature. No deleted-order recovery, refunds, exports or batch reconciliation.

Evidence: [AdminTransactionUsecase](../backend/src/main/java/com/wedu/exam_creation/payment/usecase/AdminTransactionUsecase.java), [UI hook](../frontend/presentation/hooks/Admin/useAdminTransactions.ts). Existing teacher payment and other deferred decisions remain unchanged.
