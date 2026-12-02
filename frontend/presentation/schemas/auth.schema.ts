import { z } from "zod";

const normalizedEmail = z
  .string()
  .trim()
  .toLowerCase()
  .pipe(z.email({ error: "Email không đúng định dạng" }));

export const LoginPayload = z.object({
  email: normalizedEmail,
  plainPassword: z
    .string()
    .min(8, "Mật khẩu phải từ 8 ký tự")
    .max(32, "Mật khẩu tối đa 32 ký tự"),
});

export const RegisterPayload = z.object({
  email: normalizedEmail,
  plainPassword: z
    .string()
    .min(8, "Mật khẩu phải từ 8 ký tự")
    .max(32, "Mật khẩu tối đa 32 ký tự"),
  confirmPassword: z
    .string()
    .min(8, "Mật khẩu phải từ 8 ký tự")
    .max(32, "Mật khẩu tối đa 32 ký tự"),
  username: z.string().min(1, "Tên người dùng tối thiểu 1 ký tự"),
  loginMethod: z.literal("LOCAL"),
});

export const ResetPasswordPayload = z.object({
  plainToken: z.string({ error: "Token đặt lại mật khẩu rỗng" }),
  newPassword: z
    .string()
    .min(8, "Mật khẩu phải từ 8 ký tự")
    .max(32, "Mật khẩu tối đa 32 ký tự"),
  confirmNewPassword: z
    .string()
    .min(8, "Mật khẩu phải từ 8 ký tự")
    .max(32, "Mật khẩu tối đa 32 ký tự"),
});

export const ChangePasswordPayload = z.object({
  oldPassword: z
    .string()
    .min(8, "Mật khẩu phải từ 8 ký tự")
    .max(32, "Mật khẩu tối đa 32 ký tự"),
  newPassword: z
    .string()
    .min(8, "Mật khẩu phải từ 8 ký tự")
    .max(32, "Mật khẩu tối đa 32 ký tự"),
  confirmNewPassword: z
    .string()
    .min(8, "Mật khẩu phải từ 8 ký tự")
    .max(32, "Mật khẩu tối đa 32 ký tự"),
});

export type LoginPayload = z.infer<typeof LoginPayload>;
export type RegisterPayload = z.infer<typeof RegisterPayload>;
export type ChangePasswordPayload = z.infer<typeof ChangePasswordPayload>;
export type ResetPasswordPayload = z.infer<typeof ResetPasswordPayload>;
