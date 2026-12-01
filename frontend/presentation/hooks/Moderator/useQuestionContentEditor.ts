"use client";
import { useEffect, useRef, useState } from "react";
import {
  ContentDraft,
  ImageDraft,
  contentReferences,
} from "@/presentation/utils/questionContentEditor";

const emptyImage = (): ImageDraft => ({
  description: "",
  originalUrl: "",
  file: null,
  previewUrl: "",
});

export default function useQuestionContentEditor(
  initial: () => Record<string, ContentDraft>,
  locked: boolean,
) {
  const [contents, setContents] = useState(initial);
  const [error, setError] = useState("");
  const urls = useRef(new Set<string>());
  useEffect(() => {
    const allocated = urls.current;
    return () => {
      allocated.forEach((url) => URL.revokeObjectURL(url));
      allocated.clear();
    };
  }, []);
  const update = (
    section: string,
    transform: (content: ContentDraft) => ContentDraft,
  ) => {
    if (locked) return;
    setContents((previous) => ({
      ...previous,
      [section]: transform(previous[section]),
    }));
    setError("");
  };
  return {
    contents,
    error,
    setError,
    setTemplate: (section: string, template: string) =>
      update(section, (content) => ({ ...content, template })),
    setMath: (section: string, key: string, value: string) =>
      update(section, (content) => ({
        ...content,
        math: { ...content.math, [key]: value },
      })),
    setDescription: (section: string, key: string, description: string) =>
      update(section, (content) => ({
        ...content,
        image: {
          ...content.image,
          [key]: { ...(content.image[key] ?? emptyImage()), description },
        },
      })),
    selectImage: (section: string, key: string, file: File | null) => {
      if (locked) return;
      if (
        file &&
        (!["image/jpeg", "image/png"].includes(file.type) ||
          file.size === 0 ||
          file.size > 5 * 1024 * 1024)
      ) {
        setError("Chọn ảnh JPEG/PNG không rỗng, tối đa 5 MiB.");
        return;
      }
      const previewUrl = file ? URL.createObjectURL(file) : "";
      if (previewUrl) urls.current.add(previewUrl);
      const oldUrl = contents[section].image[key]?.previewUrl;
      if (oldUrl) {
        URL.revokeObjectURL(oldUrl);
        urls.current.delete(oldUrl);
      }
      update(section, (content) => ({
        ...content,
        image: {
          ...content.image,
          [key]: { ...(content.image[key] ?? emptyImage()), file, previewUrl },
        },
      }));
    },
    insertReference: (section: string, kind: "math" | "img") =>
      update(section, (content) => {
        const used = new Set([
          ...contentReferences(content.template, kind),
          ...Object.keys(kind === "math" ? content.math : content.image),
        ]);
        let index = 0;
        while (used.has(`${kind}_${index}`)) index++;
        return {
          ...content,
          template: `${content.template}${content.template ? " " : ""}<${kind}_${index}>`,
        };
      }),
  };
}
