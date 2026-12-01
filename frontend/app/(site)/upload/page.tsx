"use client";

import NavBar from "@/presentation/components/layout/Navbar";
import useAuth from "@/presentation/hooks/Auth/useAuth";
import useUploadToQuestionBank from "@/presentation/hooks/QuestionBank/useUploadToQuestionBank";
import QuestionBankUploadList from "@/presentation/components/QuestionBank/QuestionBankUploadList";
import Loader from "@/presentation/components/layout/Loader";
import Error from "@/presentation/components/layout/Error";

export default function UploadToQuestionBank() {
  const { user, isLoadingUser } = useAuth();
  const {
    hiddenFileInput,
    subject,
    files,
    succeeded,
    failed,
    invalid,
    pendingCount,
    isSubjectLocked,
    isUploading,
    error,
    isDragging,
    setSubject,
    handleInputClick,
    onFileChange,
    handleDragOver,
    handleDragLeave,
    handleDrop,
    handleRemoveFile,
    handleClearFiles,
    handleSubmitUpload,
  } = useUploadToQuestionBank();

  return (
    <>
      {isLoadingUser ? (
        <Loader />
      ) : (
        <div className="min-h-screen bg-gray-50/50">
          <NavBar avatarUrl={user.avatarUrl} username={user.username} />

          {/* Thông báo trạng thái */}
          <div className="fixed top-20 left-1/2 -translate-x-1/2 z-50 flex flex-col gap-2 w-full max-w-md px-4 pointer-events-none">
            {error && (
              <div className="pointer-events-auto shadow-lg flex items-center gap-3">
                <Error message={error} />
              </div>
            )}
          </div>

          <main className="lg:ml-60 px-5 sm:px-10 md:px-15 lg:px-20 py-15">
            {/* Header trang */}
            <div className="mb-8">
              <h1 className="text-2xl sm:text-3xl font-bold text-gray-900 tracking-tight">
                Thêm vào ngân hàng câu hỏi
              </h1>
              <p className="text-sm text-gray-500 mt-1">
                Tải lên tệp tài liệu Word chứa câu hỏi theo định dạng chuẩn để
                hệ thống xử lý
              </p>
            </div>

            {/* Khung Form Tải lên */}
            <div className="bg-white border border-gray-200/80 rounded-2xl p-6 sm:p-8 shadow-sm space-y-6">
              {/* Nhập môn học */}
              <div>
                <label className="block text-sm font-semibold text-gray-700 mb-2">
                  Tên môn học <span className="text-red-500">*</span>
                </label>
                <input
                  type="text"
                  placeholder="Ví dụ: Lịch sử Đảng, Toán cao cấp..."
                  className="w-full px-4 py-2.5 rounded-lg border border-gray-300 focus:outline-none focus:ring-2 focus:ring-blue-500/20 focus:border-blue-600 text-sm transition"
                  value={subject}
                  onChange={(e) => setSubject(e.target.value)}
                  disabled={isUploading || isSubjectLocked}
                />
              </div>

              {/* Vùng Drag & Drop */}
              <div>
                <label className="block text-sm font-semibold text-gray-700 mb-2">
                  Tài liệu câu hỏi <span className="text-red-500">*</span>
                </label>

                <div
                  onDragOver={handleDragOver}
                  onDragLeave={handleDragLeave}
                  onDrop={handleDrop}
                  onClick={handleInputClick}
                  className={`relative flex flex-col items-center justify-center p-8 border-2 border-dashed rounded-xl cursor-pointer transition-all duration-200 ${
                    isDragging
                      ? "border-blue-500 bg-blue-50/60 scale-[1.01]"
                      : "border-gray-300 hover:border-blue-400 hover:bg-gray-50/50 bg-gray-50/20"
                  }`}
                >
                  <input
                    multiple
                    ref={hiddenFileInput}
                    type="file"
                    id="docx-input"
                    accept=".docx, application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                    className="hidden"
                    onChange={onFileChange}
                    disabled={isUploading}
                  />

                  {/* Icon minh họa Word */}
                  <div
                    className={`w-14 h-14 rounded-2xl flex items-center justify-center mb-3 transition-colors ${
                      isDragging
                        ? "bg-blue-100 text-blue-600"
                        : "bg-blue-50 text-blue-500"
                    }`}
                  >
                    <svg
                      className="w-7 h-7"
                      fill="none"
                      stroke="currentColor"
                      viewBox="0 0 24 24"
                    >
                      <path
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        strokeWidth={1.5}
                        d="M7 16a4 4 0 01-.88-7.903A5 5 0 1115.9 6L16 6a5 5 0 011 9.9M15 13l-3-3m0 0l-3 3m3-3v12"
                      />
                    </svg>
                  </div>

                  <p className="text-sm font-semibold text-gray-700 text-center">
                    Kéo và thả các tệp Word (.docx) vào đây, hoặc{" "}
                    <span className="text-blue-600 hover:underline">
                      chọn nhiều tệp
                    </span>
                  </p>
                  <p className="text-xs text-gray-400 mt-1">
                    Hỗ trợ nhiều file .docx, tối đa 50 MiB/file
                  </p>
                </div>
              </div>

              {isSubjectLocked && (
                <p className="text-sm text-gray-500">
                  Môn học được giữ chung cho danh sách này. Xóa danh sách để đổi
                  môn học.
                </p>
              )}
              <QuestionBankUploadList
                files={files}
                disabled={isUploading}
                onRemove={handleRemoveFile}
                onClear={handleClearFiles}
              />
              {!!files.length && (
                <p
                  role="status"
                  aria-live="polite"
                  className="text-sm text-gray-700"
                >
                  {succeeded} thành công · {failed} thất bại · {invalid} không
                  hợp lệ ·{" "}
                  {files.filter((item) => item.status === "queued").length} chờ
                  tải
                </p>
              )}

              {/* Nút Submit */}
              <button
                type="button"
                disabled={isUploading || pendingCount === 0}
                onClick={handleSubmitUpload}
                className="w-full flex items-center justify-center gap-2 bg-blue-600 hover:bg-blue-700 text-white font-semibold py-2.5 px-4 rounded-lg shadow-sm transition active:scale-98 disabled:opacity-50 disabled:pointer-events-none cursor-pointer"
              >
                {isUploading ? (
                  <>
                    <div className="w-4 h-4 border-2 border-white border-t-transparent rounded-full animate-spin"></div>
                    <span>Đang tải tệp lên...</span>
                  </>
                ) : (
                  <span>
                    {failed
                      ? `Tải tiếp / thử lại (${pendingCount} file)`
                      : `Tải lên ngân hàng đề (${pendingCount} file)`}
                  </span>
                )}
              </button>
            </div>
          </main>
        </div>
      )}
    </>
  );
}
