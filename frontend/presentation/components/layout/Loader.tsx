interface Props {
  message?: string;
  description?: string;
}

export default function Loader({ message, description }: Props = {}) {
  return (
    <div
      role="status"
      aria-live="polite"
      aria-label={message || "Đang tải"}
      aria-busy="true"
      className="w-full h-screen mx-auto px-4 flex flex-col gap-4 justify-center items-center"
    >
      <div className="loader" aria-hidden="true"></div>
      {message && (
        <p className="text-center text-lg font-semibold text-gray-900">
          {message}
        </p>
      )}
      {description && (
        <p className="max-w-lg text-center text-sm leading-relaxed text-gray-500">
          {description}
        </p>
      )}
    </div>
  );
}
