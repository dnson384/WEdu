# Tech stack và môi trường WEdu

## Cấu hình sinh câu hỏi thiếu qua ai-agent-service — 2027-01-01

Không thêm dependency. Chuỗi timeout: agent wall guard `285s` (`AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS`) → Java `ai.agent.timeout-seconds: 300` (connect `5s`/read `300s`; [AiAgentProperties](../backend/src/main/java/com/wedu/exam_creation/ai/properties/AiAgentProperties.java), [application.yml](../backend/src/main/resources/application.yml)) → BFF Axios `350000`ms ([ExamsRepositoryImpl.ts](../frontend/infrastructure/repositories/ExamsRepositoryImpl.ts)) → Next route `maxDuration = 360` ([route.ts](<../frontend/app/api/exam/generate/[draftId]/route.ts>)). Agent-service env: `AI_AGENT_QUESTION_TIMEOUT_SECONDS` (`120` per LLM call), `AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS` (`285`), `AI_AGENT_QUESTION_MIN_CALL_SECONDS` (`45`), `AI_AGENT_QUESTION_MAX_REGEN_ROUNDS` (`3` vòng regen/slot), `AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS` (unset → động `chunks * 2 * (1 + max_regen_rounds)`); legacy `AI_AGENT_TIMEOUT_SECONDS=30`/`AI_AGENT_MAX_REGEN_ROUNDS=2`/`AI_AGENT_MAX_TOTAL_LLM_CALLS=30` còn trong `Settings` để tương thích, endpoint sinh câu không dùng. [Contract](../ai-agent-service/docs/contracts/generate-missing-question.md), [quyết định](development-decisions.md#tối-ưu-sinh-câu-hỏi-thiếu-chunkparallelregenerate-và-chuỗi-timeout--2027-01-01).

## Cấu hình sinh đáp án qua ai-agent-service — 2026-12-29 (cập nhật 2026-12-28)

Không thêm dependency. Browser/Next 360s/360s, BFF Axios `350000`ms (`PracticeRepositoryImpl.ts`); `PracticeSubmissionService.REQUEST_NANOS=340s`, `ANSWER_NANOS=300s` cho một Future `POST /ai/generate-answers` duy nhất trên `aiAnswerExecutor` (4 luồng/queue16); `PracticeRepositoryImpl.claimAnswer` lease `360s`; `ai.agent.answer-timeout-seconds: 300` (connect 5s/read 300s, [AiAgentProperties](../backend/src/main/java/com/wedu/exam_creation/ai/properties/AiAgentProperties.java), [application.yml](../backend/src/main/resources/application.yml)), trong khi `ai.agent.timeout-seconds` áp dụng cho `/ai/generate-missing-question` (đã nâng `120 → 300` ngày 2027-01-01, xem mục đầu tài liệu). Agent-service: `AI_AGENT_ANSWER_TIMEOUT_SECONDS` (120s/LLM call, bỏ trần cộng dồn/chunk, `max_tokens=12288`), `AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS` (285s wall guard), `AI_AGENT_ANSWER_MIN_CALL_SECONDS` (45s, không phát call mới khi remaining thấp hơn), worker động `(3, 5, 7, 10)` theo `ceil(chunks/workers)*(120+60) <= 285` (6 chunk → 7 worker; bỏ `AI_AGENT_ANSWER_MAX_WORKERS`), `AI_AGENT_ANSWER_MAX_REGEN_ROUNDS` (3 vòng regen/câu, mặc định `3`; tách khỏi `AI_AGENT_QUESTION_MAX_REGEN_ROUNDS=3` của sinh câu hỏi và legacy `AI_AGENT_MAX_REGEN_ROUNDS=2`), `AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS` (unset → động `ceil(N/5)*(1+max_regen_rounds)`, 28 câu/6 chunk → 24; env số để override), trả `200` partial kèm `missing[{id, reason}]` và backend trả `503 ANSWER_GENERATION_INCOMPLETE` để retry chỉ câu thiếu; `AI_AGENT_TIMEOUT_SECONDS` (30s/call) giữ nguyên cho sinh câu thiếu/chấm ngắn và `DEEPSEEK_MODEL` nên khớp `deepseek-flash` của backend. Python không dùng AWS credential: Java đọc S3 qua `AIImageService.dataUrl` rồi gửi `imageDataUrls`. [Contract](../ai-agent-service/docs/contracts/generate-answers.md).

## ai-agent-service — 2026-12-24

Python 3.14 với `.venv` riêng tại `ai-agent-service/.venv` (tạo bằng Python native Windows `C:\Users\dnson384\AppData\Local\Programs\Python\Python314\python.exe`, bỏ qua qua `ai-agent-service/.gitignore`; PATH `python` trong môi trường này là MSYS2 UCRT64 tạo layout `bin/`, không dùng cho `.venv` Windows). [requirements.txt](../ai-agent-service/requirements.txt) khai báo range `fastapi>=0.115,<1`, `uvicorn>=0.30,<1`, `pydantic>=2.9,<3`, `pytest>=8.3,<9`, `httpx>=0.27,<1`; resolution hiện tại trong `.venv`: FastAPI 0.168.4, Starlette 1.11.2, Pydantic 2.14.4, Uvicorn 0.58.0, pytest 8.4.2, httpx 0.29.0 (Starlette cảnh báo deprecation `httpx` → `httpx2` khi dùng TestClient, không ảnh hưởng test).

Lệnh chạy trong `ai-agent-service`: `python -m venv .venv`, `.\.venv\Scripts\python.exe -m pip install -r requirements.txt`, `.\.venv\Scripts\python.exe -m pytest -q`, `.\.venv\Scripts\uvicorn.exe app.main:app --port 8001`. Env bắt buộc: `AI_AGENT_INTERNAL_API_KEY`, `DEEPSEEK_API_KEY`; tùy chọn: `DEEPSEEK_BASE_URL`, `DEEPSEEK_MODEL`, `AI_AGENT_TIMEOUT_SECONDS`, `AI_AGENT_MAX_REGEN_ROUNDS`, `AI_AGENT_MAX_TOTAL_LLM_CALLS` (xem [contract](../ai-agent-service/docs/contracts/generate-missing-question.md)). Không log secret, không đặt vào `NEXT_PUBLIC_*`. Chưa có formatter/lockfile riêng cho module này.

Backend gọi service qua `ai.agent.base-url`/`ai.agent.internal-api-key`/`ai.agent.timeout-seconds` ([AiAgentProperties](../backend/src/main/java/com/wedu/exam_creation/ai/properties/AiAgentProperties.java)); cần cấu hình đồng bộ với key nội bộ của agent-service.

## Scheduler hết hạn PLUS — 2026-12-20

UserJobs sử dụng Spring @Scheduled(fixedDelay=60000) và Clock UTC có sẵn. Không thêm dependency, biến môi trường hay scheduler riêng. MongoDB cần quyền cập nhật Users và tạo compound index accountType/plusExpiresAt. Không dùng TTL để xóa user hết hạn.

## Practice storage — 2026-12-20

Tận dụng MongoTransactionManager hiện có cho kiểm tra reference và ghi result nhúng, cùng fan-out transaction của worker. Detail/list đọc một document mỗi lần làm bài. MongoDB cần hỗ trợ transaction; không thêm dependency hoặc biến môi trường. Worker vẫn dùng lease 360s, backoff 60s, executor và timeout AI hiện hành. [Hướng dẫn chuyển đổi trong maintenance](database-schema.md#bảo-trì-khi-nâng-cấp).

## Validation và thời gian chấm trả lời ngắn — 2026-12-01

Không dependency/config mới. Dùng executor aiAnswerExecutor và provider client sẵn có: HTTP connect5s/read30s, Future chấm45s/câu, tổng tối đa300s bao gồm thời gian còn lại của submit; worker lease360s và failure backoff60s. Prompt grader short-answer-v1 cùng model làm phiên bản cache. Backend tests mock AI/HTTP/Mongo, không gọi dịch vụ thật. PracticeSubmissionServiceTest có @Timeout(10) để chặn vòng chờ giả lập chạy vô hạn. Spotless dùng spotlessFiles là regex (không glob/comma list); Windows chạy theo từng tên file khi cần scope. [Commands và giới hạn](short-answer-ai-grading-report.md).

## Cấu hình executor AI sinh đáp án — 2026-11-30

Không thêm dependency/config môi trường. AIAnswerGenerationConfig.aiAnswerExecutor thay bean practiceAnswerExecutor:4 luồng, queue16, prefix ai-answer-, shutdownNow khi context đóng. PracticeSchedulingConfig giữ scheduler2 luồng. Giữ HTTP connect5s/read30s, Future45s, complete300s, BFF330s/browser360s và các giới hạn ảnh. Sau chuyển/xóa package, clean Maven target để không scan hoặc chạy class/test cũ; scoped Spotless và targeted tests chạy trước full suite. [Commands/results](ai-answer-module-refactor-report.md).

## Editor nội dung đáp án — 2026-11-29

Không thêm dependency/formatter/config. Dùng ContentDTO/VariablesDTO, KaTeX/ReferencedContent/QuestionContentEditor và S3Service có sẵn. Multipart PATCH qua Next nodejs FormData và Axios, không tự gán boundary. Giới hạn10 ảnh JPEG/PNG ≤5 MiB mỗi lần lưu; S3Service kiểm MIME thật bằng Tika. Key mới media/answers/<uuid>.<ext>; object URL preview được revoke khi thay ảnh/unmount. AI vẫn dùng timeout/executor/usage/budget hiện có, không thêm dịch vụ sinh ảnh. [Lệnh validation và giới hạn](answer-content-implementation-report.md).

## Giới hạn xử lý submit đồng bộ — 2026-11-29

Không thêm dependency/config môi trường. PracticeSubmissionService giới hạn300s/request; trên ThreadPoolExecutor4 luồng + queue16 (reject khi đầy). BFF Axios330s chỉ submit/retry, API route nodejs/maxDuration360s; browser Axios360s. Các API khác giữ timeout20s ở adapter. Deployment proxy/hosting phải cho phép request dài tương ứng; maxDuration không tự thay cấu hình proxy hoặc giới hạn nhà cung cấp. Hủy Future không bảo đảm provider ngừng tính phí; không tự retry khi kết quả chưa rõ. Scheduling hai luồng giữ cho regrade/cleanup, không còn scheduled generation. **Cập nhật 2026-12-28:** mỗi Future tạo đáp án tối đa120s (thay 45s), lease đáp án150s (thay 60s), HTTP sang agent connect5s/read110s; cấu hình hiện hành tại [mục 2026-12-28](#cấu-hình-sinh-đáp-án-qua-ai-agent-service--2026-12-28), provider connect5s/read30s vẫn áp dụng cho `AIAnswerGenerationService.request()` (chấm trả lời ngắn). [Validation và giới hạn gốc](practice-synchronous-submit-report.md).

## Worker và validation làm đề — 2026-11-29

Không thêm dependency. Module practice bật Spring scheduling độc lập cờ payment; claim dữ liệu bền vững bằng Mongo findAndModify, scheduler hai luồng cho chấm lại/cleanup; tạo đáp án theo submit/retry đồng bộ bằng executor riêng. Lời gọi AI tạo đáp án dùng RestClient với connect timeout 5 giây, read timeout 30 giây; không thay client sinh câu hỏi hiện có. Ảnh lấy bằng S3Client, kiểm MIME bằng Tika, tối đa 5 MiB/ảnh, 12 ảnh và 24 MiB dữ liệu base64/câu. Dùng model/pricing/usage/budget DeepSeek hiện có. [Lệnh validation, kết quả và giới hạn](practice-implementation-report.md). **Cập nhật 2026-12-28:** sinh đáp án dùng RestClient sang `ai-agent-service` connect5s/read110s ([mục 2026-12-28](#cấu-hình-sinh-đáp-án-qua-ai-agent-service--2026-12-28)); RestClient connect5s/read30s trên `AIAnswerGenerationService.request` vẫn dùng cho chấm trả lời ngắn.

## Validation gỡ refund/tra cứu DB — 2026-11-19

Không thêm dependency. Format Java bằng Spotless scoped; formatter frontend là Prettier đã cache và ESLint scoped. Clean backend trước test để tránh class refund cũ trong target. Sau khi xóa Next routes, regenerate typegen và bỏ generated .next/dev/types cũ trước TypeScript/build. Không sửa tsconfig/formatter config. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md) ghi lệnh, kết quả và giới hạn; không cần REFUND_ENABLED khi chạy app.

## Frontend origin cho Google/OTP qua proxy — 2026-11-18

Thêm biến server-only `FRONTEND_URL=https://<frontend-public-host>` vào môi trường Next (`frontend/.env` cho local), cùng origin với `FRONTEND_URL` của Spring. Khởi động lại Next sau khi sửa biến; nếu domain ngrok thay đổi, cập nhật cả hai môi trường. BFF lấy `.origin` từ URL HTTP(S) không chứa credentials, fallback request origin khi biến trống/chưa đặt. Dùng cho redirect Google và kiểm origin mutation auth. Giữ `BACKEND_URL` cho server-to-server và `GOOGLE_OAUTH_BASE_URL` cho backend browser truy cập được; tunnel port3000 không tự expose backend port8080. Không thêm dependency. [Validation](current-status.md#frontend-origin-cho-googleotp-qua-proxy--2026-11-18).

## Payment embedded VNPay - 2026-11-18

No dependency or YAML change. payment.storage-migration.enabled defaults false via @Value; normal startup checks embedded schema readiness. Run maintenance migration with --payment.storage-migration.enabled=true --payment.vnpay.enabled=false --payment.refund.enabled=false while other application/AI/refund writers are stopped. Restart with migration disabled and normal flags after completion. Replica-set transactions and collection/index permissions are required. No normal runtime creates VnpayTransactions.

Tests use existing JUnit/Mockito/AssertJ/MockMvc; optional Mongo tests use WEDU_PAYMENT_TEST_MONGO_URI and disposable databases. Windows mvnw.cmd failed before Maven startup earlier in this session; installed Maven runs the same Spotless configuration, scoped to changed Java files. [Operation and validation](payment-storage-refactor-report.md).

## Cấu hình Auth OTP/Google — 2026-11-13

Cập nhật 2026-11-14: `application.yml` khai báo `spring.security.oauth2.client.registration.google.redirect-uri` là `{baseUrl}/auth/login/oauth2/code/{registrationId}`. SecurityConfig đồng bộ OAuth redirection baseUri `/auth/login/oauth2/code/*` và filter-chain matcher; SecurityConstants chỉ public callback Google chính xác. Với request tới `http://localhost:8080`, callback là `http://localhost:8080/auth/login/oauth2/code/google`. YAML parse/property và8 tests OAuth/JWT filter đạt; chưa xác nhận Google Console hoặc đăng nhập Google thật. Nếu có environment override redirect-uri, cập nhật override theo URL mới và khởi động lại backend.

Không thêm dependency. Backend bắt buộc OTP_SECRET riêng ít nhất32 ký tự, cấp qua environment/IDE/deployment (Spring không tự nạp .env). Dùng GOOGLE_CLIENT_ID/GOOGLE_CLIENT_SECRET, FRONTEND_URL và SMTP hiện có. Property frontend là app.frontend.url. Đăng ký authorized redirect URI chính xác <backend-public-origin>/auth/login/oauth2/code/google trong Google Console. Nếu reverse proxy, cấu hình SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_REDIRECT_URI tới URI public đó; không dựa vào host nội bộ.

Next dùng BACKEND_URL cho server-to-server; GOOGLE_OAUTH_BASE_URL là backend URL browser truy cập được (fallback BACKEND_URL). Tất cả secrets/verifier xử lý server, không đặt NEXT_PUBLIC. Backend session OAuth path=/, HttpOnly/SameSite=Lax; đặt SESSION_COOKIE_SECURE=true khi deployment HTTPS (mặc định false cho localhost). Cần sticky sessions nếu nhiều backend replicas vì state tạm nằm trong HttpSession. JWT API vẫn stateless.

Backend migration chỉ dùng Java, không cần Node.js/mongosh. Trong maintenance window sau backup/dừng writers, chạy từ backend: `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--auth.migration.enabled=true"`. Hoặc đặt AUTH_MIGRATION_ENABLED=true trong môi trường chạy/IDE. Flag mặc định false, tắt lại sau khi hoàn tất. Spring vẫn cần environment ứng dụng hiện có, không tự nạp .env. Runner chạy trước AuthIndexConfig; usecase kiểm toàn bộ dữ liệu rồi mới ghi, repository chuẩn hóa email/cleanup field+index cũ/nâng LOCAL đã có Google link thành MIXED. Không thêm dependency; DDL/bulk không atomic nên không mở traffic/writers/jobs trong maintenance. [Validation/chi tiết](auth-java-migration-implementation-report.md).

## Refund configuration and checks — 2026-11-09

**Đã gỡ khỏi phạm vi KLTN ngày 2026-11-19.** Không còn route, service, job hoặc model runtime của flow này. Dữ liệu lịch sử không bị xóa trên DB thật. [Báo cáo gỡ hoàn tiền và tra cứu DB](refund-removal-report.md) ghi nhận phạm vi hiện hành; [báo cáo cũ](refund-implementation-report.md) chỉ là lịch sử triển khai.

REFUND_ENABLED/payment.refund.enabled đã bỏ khỏi application.yml; không còn refund polling/index initialization/SMTP refund. Các cấu hình VNPay còn phục vụ checkout/verify.

## Snapshot hiện tại — 2026-11-06

Đối chiếu source/config tại commit `abcde6e`. Phiên bản khai báo và lockfile được tách rõ: frontend Next ^16.1.6 → lock 16.3.5, React 19.2.3, TypeScript ^5 → lock 5.9.3; backend Spring Boot 4.0.6/Java 17; exporter Express 5.2.1/TypeScript 6.0.3. Không suy phiên bản triển khai thực từ node_modules. Payment không thêm dependency; dùng RestClient/Mongo transaction/JavaMailSender sẵn có.

Các mục có ngày cũ là bằng chứng lịch sử của từng lần triển khai; khi mâu thuẫn, dùng snapshot hiện tại và source được dẫn. Không suy ra production hoặc kiểm thử end-to-end đã đạt từ việc có code.

## Validation checkout sạch — 2026-11-01

Các staged snapshot frontend tại `9c997a0`/`1e36f83` qua Webpack compile nhưng thất bại ở TypeScript với TS1261: Git lưu [draftRepositoryImpl.ts](../frontend/infrastructure/repositories/draftRepositoryImpl.ts) và [userRepositoryImpl.ts](../frontend/infrastructure/repositories/userRepositoryImpl.ts), trong khi imports dùng PascalCase. Working tree Windows có thể mang casing khác nên kết quả build tại working tree không chứng nhận checkout từ Git. Không đổi tên file hoặc sửa import trong lượt tài liệu; ghi nhận kết quả ở [current-status](current-status.md#snapshot-main-sau-merge-ai-và-quản-lý-tài-khoản--2026-11-01).

## Quản lý usage/budget AI — 2026-11-01

Khi đổi package/move class Java, chạy `mvn clean compile` (hoặc Maven wrapper) trước khi khởi động lại. Incremental compile có thể giữ class ở package cũ trong target/classes; component scan khi đó gặp hai bean cùng tên dù source chỉ còn một. Đã xác nhận trường hợp `ai.service` → `ai.usecase`; không xử lý bằng đổi tên bean hoặc bật bean overriding. Hai test dùng constructor package-private phải cùng package `ai.usecase`.

Không thêm dependency. Backend dùng RestClient/ObjectMapper, MongoTemplate aggregation, MapStruct và BigDecimal có sẵn; frontend dùng TanStack Query và SVG, không thêm chart/test runner.

BudgetDTO.IntegerDeserializer dùng `tools.jackson` (Jackson 3 của Spring MVC) để từ chối quota/revision JSON không nguyên, tránh coercion thập phân thành Long. ObjectMapper `com.fasterxml.jackson` hiện có của provider/JWT và JacksonConfig giữ nguyên; không thay cấu hình JSON toàn hệ thống.

[application.yml](../backend/src/main/resources/application.yml) bổ sung `ai.pricing.version=deepseek-2026-11-01-peak-usd`, map `ai.pricing.models.<model>.input-cache-hit/input-cache-miss/output` với đơn vị USD/triệu token. Giá cao điểm snapshot 01/11: deepseek-flash = 0.006/0.3/1.2; deepseek-v4-pro = 0.044/1.32/3.96. Đây là ước tính, không áp dụng lịch giảm giá; cần cập nhật cấu hình/version khi giá đổi hoặc thêm model. Nguồn: [DeepSeek pricing](https://api-docs.deepseek.com/quick_start/pricing/).

DeepSeekBalanceService dùng api-key/base-url hiện có, GET `/user/balance`, cache process-local 60 giây gồm cả attempt thất bại; connect/read timeout riêng mỗi loại 5 giây. Không đổi generation timeout/retry. Không thêm secrets hoặc NEXT_PUBLIC credentials. Mongo account cần quyền tạo hai index AiUsage. Budget do admin lưu trong DB; không có hạn mức nội bộ mặc định khi collection chưa có cấu hình.

Validation và giới hạn môi trường ở [current-status](current-status.md#quản-lý-usagebudget-ai--2026-11-01); lệnh build/test của các module giữ nguyên.

## Upload ảnh trong editor câu hỏi — 2026-10-29

Không thêm dependency. Editor dùng KaTeX/React Query hiện có. [next.config.ts](../frontend/next.config.ts) đặt experimental.proxyClientMaxBodySize = 65 MiB, đồng bộ Spring max-request-size 65 MB để proxy không cắt multipart nhiều ảnh ở mặc định 10 MiB (đối chiếu source Next cài trong node_modules). Giới hạn nghiệp vụ vẫn 5 MiB/ảnh JPEG/PNG, tối đa 10 ảnh/upload request; Next PATCH giới hạn payload JSON 1 MiB. Backend tái sử dụng S3Service.uploadImageFile, không đổi cấu hình Spring. [API](api-reference.md).

## Phạm vi bằng chứng

Đối chiếu manifest/config/lockfile ngày 2026-11-06. Phiên bản trong bảng là range/giá trị **khai báo**, không phải phiên bản runtime đã triển khai. Trạng thái `implemented/partial/missing/unknown` được định nghĩa tại [current-status.md](current-status.md). Không truy cập production, `.env` hoặc secrets.

## Backend

Nguồn chính: [pom.xml](../backend/pom.xml), [Maven wrapper](../backend/.mvn/wrapper/maven-wrapper.properties), [Dockerfile](../backend/Dockerfile).

| Dependency/cấu hình | Phiên bản | Mục đích được xác minh |
| --- | --- | --- |
| Java | 17 | Compiler target và image Temurin runtime. |
| Spring Boot parent | 4.0.6 | Quản lý dependency/plugin và ứng dụng Spring. |
| Maven wrapper distribution | 3.9.14 | Build backend; wrapperVersion 3.3.4 không phải Maven runtime. |
| `spring-boot-starter-webmvc` | Do Boot quản lý | REST controllers, servlet stack. |
| Security, security-oauth2-client | Do Boot quản lý | JWT filter, method security, Google OAuth2. |
| Data MongoDB, starter-mongodb | Do Boot quản lý | MongoTemplate, document mapping. Cả hai starter hiện cùng được khai báo. |
| `spring-boot-transaction` | Do Boot quản lý | Transaction annotations/manager. |
| `spring-boot-starter-mail` | Do Boot quản lý | JavaMailSender gửi reset password, từ chối DOCX và kết quả payment; payment có outbox retry riêng. |
| JJWT api/impl/jackson | 0.13.0 | HMAC JWT, claims, parse/validate token. |
| AWS SDK `s3` | 2.46.16 | Upload/list/delete S3 và presigned GET. |
| Apache Tika core | 3.3.1 | Detect MIME ảnh; DOCX dùng extension và ZIP-entry checks của Java ZipInputStream. |
| MapStruct + processor | 1.6.3 | Entity/document/DTO mappers; processor ở compile và testCompile. |
| Lombok | Do Boot quản lý | Accessors, constructors, builder, logging annotations. |
| springdoc-openapi-starter-webmvc-ui | 3.0.3 | OpenAPI/Swagger; paths được public trong security constants. |
| Các starter `*-test` | Do Boot quản lý | MVC, security/OAuth2, MongoDB test; code dùng JUnit Jupiter, Mockito, AssertJ, MockMvc. |

Ví dụ sử dụng: [JwtTokenProvider](../backend/src/main/java/com/wedu/exam_creation/security/infrastructure/provider/JwtTokenProvider.java), [S3Service](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java), [MailService](../backend/src/main/java/com/wedu/exam_creation/mail/service/MailService.java), [MongoConfig](../backend/src/main/java/com/wedu/exam_creation/config/MongoConfig.java). DeepSeek dùng Spring `RestClient`, exporter/Telegram dùng `RestTemplate`, không có SDK AI riêng trong manifest. Pandoc được gọi bằng `ProcessBuilder`, không phải thư viện Maven: [PandocConverter.parse](../backend/src/main/java/com/wedu/exam_creation/importer/infrastructure/pandoc/PandocConverter.java).

## Frontend

Nguồn range: [package.json](../frontend/package.json); version đã resolve nằm trong [package-lock.json](../frontend/package-lock.json). Bảng là dependency trực tiếp, trừ dòng Zod được ghi rõ.

| Dependency | Khai báo | Vai trò/bằng chứng |
| --- | --- | --- |
| Next.js | ^16.1.6 | App Router, route handlers, `proxy.ts`, `next/image`. |
| React / React DOM | 19.2.3 | UI, hooks, client/server component. |
| TypeScript | ^5 | Strict types; [tsconfig.json](../frontend/tsconfig.json). |
| TanStack React Query | ^5.90.21 | Cache/query/invalidate; [QueryProvider](../frontend/provider/QueryProvider.tsx). |
| Axios | ^1.13.2 | Gọi Next API và backend; [AuthRepositoryImpl](../frontend/infrastructure/repositories/AuthRepositoryImpl.ts). |
| JOSE | ^6.2.3 | Verify JWT ở [proxy.ts](../frontend/proxy.ts). |
| Tailwind CSS / @tailwindcss/postcss | ^4 | CSS utility pipeline; [globals.css](../frontend/app/globals.css), [postcss.config.mjs](../frontend/postcss.config.mjs). |
| Framer Motion | ^12.43.0 | Animation; tra imports trong `presentation/components` và trang `(site)`. |
| Lucide React | ^0.577.0 | Có import thực trong [Navbar](../frontend/presentation/components/layout/Navbar.tsx) và [QuestionFilesPage](../frontend/app/(site)/moderator/question-files/page.tsx); SVG icons cũ vẫn có. |
| KaTeX | ^0.16.32 | Render math; [QuestionContent](../frontend/presentation/components/Exam/QuestionContent.tsx). |
| isomorphic-dompurify | ^2.35.0 | Khai báo dependency; không xem việc có package là bằng chứng mọi HTML đã được sanitize. |
| dotenv | ^17.2.3 | Khai báo dependency; không suy ra Spring backend nạp `.env`. |
| ESLint / eslint-config-next | ^9 / 16.1.1 | Next vitals/TypeScript rules, lint script. |
| eslint-plugin-unused-imports | ^4.4.1 | Rule `unused-imports/no-unused-imports: error`. |
| eslint-plugin-unicorn | ^64.0.0 | Chỉ khai báo; chưa bật trong [eslint config](../frontend/eslint.config.mjs). |
| @types/node / react / react-dom | ^20 / ^19 / ^19 | Compile-time type declarations, không xác định Node runtime. |
| Zod (gián tiếp) | Lockfile 4.3.2 | Schema và `z.flattenError`; chưa là direct dependency: [auth.schema.ts](../frontend/presentation/schemas/auth.schema.ts). |

TypeScript `strict`, `noEmit`, target ES2017, bundler resolution; alias `@/*` trỏ root frontend. Không thấy formatter config hoặc automated frontend test script. Cấu hình Next image cho phép hostname S3 cụ thể: [next.config.ts](../frontend/next.config.ts). Runtime Node/deployment thật: **unknown**.

## Exporter service

Nguồn: [package.json](../exporter-service/package.json), [tsconfig.json](../exporter-service/tsconfig.json), [app.ts](../exporter-service/src/app.ts).

| Dependency | Khai báo | Mục đích |
| --- | --- | --- |
| Express / @types/express | ^5.2.1 / ^5.0.6 | HTTP route/controller và types. |
| TypeScript / tsx | ^6.0.3 / ^4.23.0 | Compile, dev watch và chạy test TypeScript bằng Node.js. |
| ts-node | ^10.9.2 | Được khai báo; scripts hiện dùng tsx/tsc/node. |
| @types/node | ^26.1.0 | Node types, không phải runtime requirement đã pin. |
| docx | ^9.7.1 | Document, paragraphs, images, packing. |
| JSZip | ^3.10.1 | Mở DOCX ZIP và thay math XML. |
| mathjax-full | ^3.2.1 | LaTeX → MathML. |
| mathml2omml | ^0.5.0 | MathML → Office Math XML. |
| image-size | ^2.0.2 | Kích thước ảnh trong builders. |

[generateWordFile.ts](../exporter-service/src/routes/exporter/usecase/generateWordFile.ts), [latexToOmml.ts](../exporter-service/src/routes/exporter/infrastructure/converter/latexToOmml.ts) và builders là bằng chứng pipeline. ESM + NodeNext, strict, noUncheckedIndexedAccess/exactOptionalPropertyTypes; `types: []`, `outDir/rootDir` comment. `npm start` đòi `dist/app.js`, nên cấu hình output hiện chưa khớp.

## Cập nhật tích hợp 24/10/2026

Không thêm dependency mới cho question-file flow. Java ZipInputStream kiểm DOCX có `[Content_Types].xml`/`word/document.xml`, Normalizer/Locale chuẩn hóa filename; Spring ContentDisposition tạo tên tải UTF-8. AWS S3 list dùng continuation token, signed GET 60 phút với attachment. React Query/Lucide phục vụ UI moderator. [S3Service](../backend/src/main/java/com/wedu/exam_creation/storage/service/S3Service.java), [files UI](../frontend/app/(site)/moderator/question-files/page.tsx).

Backend avatar giới hạn 5 MiB; question-file 50 MiB, Spring multipart vẫn 50 MB/file và 65 MB/request theo configuration. Frontend upload page ghi50 MB; StorageService.uploadFileToQuestionBank trả Promise<string> tương ứng S3 key. Không coi đây là một package MIME/DOCX mới.

Kiểm thử storage hiện tập trung tại [S3ServiceTest](../backend/src/test/java/com/wedu/exam_creation/storage/service/S3ServiceTest.java) và [StorageControllerTest](../backend/src/test/java/com/wedu/exam_creation/storage/controller/StorageControllerTest.java). Bộ test dùng Mockito tại ranh giới S3 và MockMvc cho hai route multipart. Ca kiểm duyệt tệp thuộc [ModeratorControllerTest](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java).
## Lệnh thực tế

Chạy trong module; không có root build command.

| Module | Install | Run | Build | Lint/test |
| --- | --- | --- | --- | --- |
| frontend | `npm ci` | `npm run dev` / `npm start`, cổng 3000 | `npm run build` | `npm run lint`; không có test script |
| backend Windows | Maven wrapper tự lấy distribution/dependencies | `./mvnw.cmd spring-boot:run` | `./mvnw.cmd clean package` | `./mvnw.cmd test`; lọc: `./mvnw.cmd -Dtest=UserUsecaseTest test` |
| backend Unix | Như Windows | `./mvnw spring-boot:run` | `./mvnw clean package` | `./mvnw test` |
| exporter | `npm ci` | `npm run dev`, cổng 8000; `npm start` có caveat output | `npm run build` | `npm test` chạy `node:test` qua tsx; không có lint script |

Không coi việc script tồn tại là build/test đã pass. Backend Docker build bỏ tests. Không thấy coverage threshold được cấu hình trong manifest/config hiện tại.

## Cấu hình và tích hợp ngoài

Nguồn [application.yml](../backend/src/main/resources/application.yml), [S3Config](../backend/src/main/java/com/wedu/exam_creation/config/S3Config.java), [DeepSeekProperties](../backend/src/main/java/com/wedu/exam_creation/ai/properties/DeepSeekProperties.java), [frontend proxy](../frontend/proxy.ts).

| Nhóm | Tên biến/config được tham chiếu | Lưu ý |
| --- | --- | --- |
| MongoDB | `MONGO_DB_USER`, `MONGO_DB_PASSWORD` | SRV; DB `test001`; topology/index thực **unknown**. |
| JWT | `JWT_ACCESS_SECRET`, `JWT_REFRESH_SECRET` | Base64 HMAC; frontend server dùng cùng access secret. |
| Google | `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | OAuth scopes openid/profile/email. |
| AWS | `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` | StaticCredentialsProvider; region ap-southeast-2; bucket từ config. |
| AI | `DEEPSEEK_API_KEY`, `ai.deepseek.*` | Base api.deepseek.com, model config deepseek-flash; property timeout 30 giây chưa được client áp dụng. |
| SMTP | `MAIL_APP_USERNAME`, `MAIL_APP_PASSWORD` | smtp.gmail.com:587, STARTTLS. |
| Telegram | `TELEGRAM_QUESTION_BOT_TOKEN`, `TELEGRAM_S3_BOT_TOKEN`, `TELEGRAM_CHAT_ID` | Hai bot gửi HTTP sendMessage. |
| Liên service | `FRONTEND_URL`, `EXPRESS_EXPORTER_URL` | Reset link; exporter base ghép `+ "exam"`. |
| Frontend | `NEXT_PUBLIC_BACKEND_DEV_URL`, `NEXT_PUBLIC_BACKEND_PROD_URL`, `BACKEND_URL` | Repository và proxy dùng các nguồn URL khác nhau; không đặt secret vào NEXT_PUBLIC. |

Không thấy loader `.env` backend trong source/config đã khảo sát. Cần cấp biến qua môi trường/IDE/deployment. Pandoc phải có trên PATH và backend cần quyền ghi workspace `static/uploads`; Dockerfile hiện chưa chuẩn bị hai phần đó. Không xác nhận kết nối dịch vụ hay secrets thực tế.

## Dependency preview DOCX — 2026-10-25

Frontend thêm docx-preview ^0.4.1 (lock 0.4.1), phụ thuộc JSZip (lock 3.10.2), import động tại [useQuestionFilePreview](../frontend/presentation/hooks/Moderator/useQuestionFilePreview.ts). Render HTML/MathML chỉ đọc phía browser, không cài converter server và không dùng viewer bên thứ ba. [package.json](../frontend/package.json), [lockfile](../frontend/package-lock.json). Không thay lệnh build/test.

## Kiểm tra kiểm duyệt tệp — 2026-10-25

Không thêm dependency/config SMTP/Telegram. Tái sử dụng JavaMailSender gửi email text/plain; lỗi chỉ log, không retry. Backend chạy `mvn -q test`; frontend không còn bộ test sau khi xóa theo yêu cầu; không có npm test script. Không đổi dependency/lockfile vì không có dependency test riêng được thêm. `mvn -q test`: **244 tests**, 0 failures/errors, gồm **27** cases [ModeratorQuestionFileReviewTest](../backend/src/test/java/com/wedu/exam_creation/moderator/controller/ModeratorControllerTest.java) và **1** ca email từ chối (nay thuộc [MailServiceTest](../backend/src/test/java/com/wedu/exam_creation/mail/service/MailServiceTest.java)) mới. Frontend từng đạt 9 kiểm tra BFF/hook/form/preview DOCX trong JSDOM trước khi bộ test được xóa theo yêu cầu; hiện không còn file test frontend trong dự án. TypeScript, ESLint các file liên quan và production build đã đạt cho phần application code không đổi. AWS/SMTP/Pandoc thật và trình duyệt thật chưa kiểm tra; JSDOM dùng polyfill dialog.

## Backend VNPay setup — 2026-11-05

No new dependency. Java HmacSHA512/SecureRandom, Spring RestClient(connect5s/read10s), MongoTransactionManager and JavaMailSender. SMTP connect5s/read-write10s bounds email lease work. Supply VNPAY_ENABLED,VNPAY_TMN_CODE,VNPAY_HASH_SECRET,VNPAY_PAYMENT_URL,VNPAY_QUERY_URL,VNPAY_RETURN_URL; optional VNPAY_BANK_CODE(default blank),VNPAY_SERVER_IP(default127.0.0.1). Current application.yml requires the non-optional env values; Spring does not automatically load .env. Do not log/expose secrets or signed URLs.

Restart backend to load endpoints/index creation; Mongo must support transactions and creating the unique sparse request hash index. Register an externally reachable HTTPS /payment/vnpay/ipn URL with VNPay separately; source code does not configure the merchant. Return receipts and querydr are independently verified by backend. Optional Mongo integration tests require WEDU_PAYMENT_TEST_MONGO_URI pointing to a dedicated test replica set and use a fresh wedu_payment_test_<uuid> database.

Validation 2026-11-05: payment/entitlement/gateway suite 64 passed, 5 Mongo integration tests skipped (no dedicated replica set). Full mvn -q test: 445 tests, 438 passed, 2 existing failures (AiUsageRepositoryImplTest.updatesOnlyExpectedRevisionAndAllowsClearingOneLimit; ReviewPendingQuestionUsecaseTest.invalidInputDoesNotReadOrWrite), 5 skipped. No real VNPay/SMTP end-to-end certification.

## Frontend payment setup — 2026-11-06

No new dependency or package script; Next/React/TypeScript, TanStack Query and Axios remain in use. Set server-side BACKEND_URL to reachable Spring API; the existing adapter also retains development/production backend URL fallbacks. Never put merchant credentials in NEXT_PUBLIC variables. Rewrite creation requires BACKEND_URL and a frontend restart/build after config edits. Current development origin allows pessimism-shimmy-expansive.ngrok-free.dev.

Register the externally reachable HTTPS /payment/vnpay/ipn URL with VNPay separately. /me/bill is the Return page, not the IPN endpoint. Signed receipts are kept in memory and stripped from the browser address; reload/closing the tab can lose an unconfirmed receipt, so IPN/querydr still matter. Matching backend payment endpoints are already available in main through PR #131; this frontend commit adds the UI and BFF on that updated base.

Validation 2026-11-06: npm run build, TypeScript --noEmit --incremental false and ESLint for all20 frontend payment files passed. Six temporary harnesses passed: missing-order, signed Return, Return BFF, new-tab, reconciliation and IPN proxy. They mock services/React JSDOM and do not certify live sandbox payment, SMTP delivery or a browser checkout.
