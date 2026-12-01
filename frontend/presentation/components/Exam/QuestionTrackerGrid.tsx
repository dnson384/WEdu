export interface QuestionTrackerStateStyle {
  label: string;
  className: string;
}
export interface QuestionTrackerItem<State extends string> {
  id: string;
  order: number;
  type: string;
  state: State;
}
export default function QuestionTrackerGrid<State extends string>({
  items,
  states,
  legendStates,
  activeId,
  onNavigate,
}: {
  items: QuestionTrackerItem<State>[];
  states: Record<State, QuestionTrackerStateStyle>;
  legendStates: readonly State[];
  activeId: string | null;
  onNavigate: (id: string) => void;
}) {
  const types = Array.from(new Set(items.map((item) => item.type)));
  return (
    <>
      <nav
        className="mt-5 max-h-64 space-y-4 overflow-y-auto p-1 xl:max-h-[45vh]"
        aria-label="Đi đến câu hỏi"
      >
        {types.map((type) => (
          <div key={type}>
            <h3 className="mb-2 text-xs font-semibold text-gray-500">{type}</h3>
            <div className="grid grid-cols-[repeat(auto-fill,minmax(2.5rem,1fr))] gap-2">
              {items
                .filter((item) => item.type === type)
                .map((item) => (
                  <button
                    type="button"
                    key={item.id}
                    onClick={() => onNavigate(item.id)}
                    aria-label={`Câu ${item.order}: ${states[item.state].label}`}
                    aria-current={activeId === item.id ? "location" : undefined}
                    className={`flex h-10 items-center justify-center rounded-lg border text-sm font-semibold transition hover:brightness-95 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-blue-600 ${states[item.state].className} ${activeId === item.id ? "ring-2 ring-blue-400 ring-offset-2" : ""}`}
                  >
                    {item.order}
                  </button>
                ))}
            </div>
          </div>
        ))}
      </nav>
      <div className="mt-5 flex flex-wrap gap-x-3 gap-y-2 border-t border-gray-100 pt-4 text-xs text-gray-500">
        {legendStates.map((state) => (
          <span key={state} className="flex items-center gap-1.5">
            <span
              aria-hidden="true"
              className={`h-3 w-3 rounded border ${states[state].className}`}
            />
            {states[state].label}
          </span>
        ))}
        <span className="flex items-center gap-1.5">
          <span
            aria-hidden="true"
            className="h-3 w-3 rounded border border-blue-400 ring-1 ring-blue-400 ring-offset-1"
          />
          Đang xem
        </span>
      </div>
    </>
  );
}
