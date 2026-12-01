"use client";
import { useEffect, useState } from "react";
import { practiceQuestionAnchor } from "@/presentation/utils/practiceProgress";

export default function useQuestionNavigation(ids: string[], enabled: boolean) {
  const [activeId, setActiveId] = useState<string | null>(null);
  useEffect(() => {
    if (!enabled || !ids.length) return;
    let frame: number | null = null;
    const update = () => {
      frame = null;
      const current = ids.find((id) => {
        const element = document.getElementById(practiceQuestionAnchor(id));
        return element && element.getBoundingClientRect().bottom > 128;
      });
      setActiveId(current ?? ids[ids.length - 1]);
    };
    const schedule = () => {
      if (frame === null) frame = window.requestAnimationFrame(update);
    };
    schedule();
    window.addEventListener("scroll", schedule, { passive: true });
    window.addEventListener("resize", schedule);
    return () => {
      window.removeEventListener("scroll", schedule);
      window.removeEventListener("resize", schedule);
      if (frame !== null) window.cancelAnimationFrame(frame);
    };
  }, [ids, enabled]);
  function goToQuestion(id: string) {
    const element = document.getElementById(practiceQuestionAnchor(id));
    if (!element) return;
    setActiveId(id);
    element.focus({ preventScroll: true });
    element.scrollIntoView({
      block: "start",
      behavior: window.matchMedia("(prefers-reduced-motion: reduce)").matches
        ? "auto"
        : "smooth",
    });
  }
  return { activeId, goToQuestion };
}
