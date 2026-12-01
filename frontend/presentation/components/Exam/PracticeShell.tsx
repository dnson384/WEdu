"use client";
import { ReactNode } from "react";
import Link from "next/link";
import NavBar from "@/presentation/components/layout/Navbar";
import useAuth from "@/presentation/hooks/Auth/useAuth";

export default function PracticeShell({
  title,
  titleAction,
  children,
  wide = false,
  backHref = "/exam/all",
  backLabel = "Danh sách đề",
}: {
  title: string;
  titleAction?: ReactNode;
  children: ReactNode;
  wide?: boolean;
  backHref?: string;
  backLabel?: string;
}) {
  const { user, isLoadingUser } = useAuth();
  return (
    <div
      className={
        wide ? "min-h-screen bg-blue-50/50" : "min-h-screen bg-slate-50"
      }
    >
      <NavBar avatarUrl={user.avatarUrl} username={user.username} />
      <main
        className={
          wide
            ? "lg:ml-60 px-4 pb-10 pt-20 sm:px-8 lg:px-10 xl:px-12"
            : "lg:ml-60 max-w-6xl px-5 py-20 space-y-6"
        }
      >
        <div className={wide ? "mx-auto max-w-7xl space-y-6" : "space-y-6"}>
          <Link
            className="inline-flex items-center gap-2 text-sm font-medium text-blue-600 transition hover:text-blue-800"
            href={backHref}
          >
            ← {backLabel}
          </Link>
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h1
              className={
                wide
                  ? "text-2xl font-bold leading-snug text-gray-900 sm:text-3xl"
                  : "text-3xl font-bold"
              }
            >
              {title}
            </h1>
            {titleAction}
          </div>
          {isLoadingUser ? <p>Đang tải tài khoản…</p> : children}
        </div>
      </main>
    </div>
  );
}
