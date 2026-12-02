package com.wedu.exam_creation.common.dto.user.request;

import com.wedu.exam_creation.common.util.EmailNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class NewUserRequestDTO {
    @Email(message = "Email không đúng định dạng")
    @NotBlank(message = "Email không được để trống")
    @Pattern(
            regexp = "^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$",
            message = "Email không được chứa ký tự Unicode")
    private String email;

    @NotBlank(message = "Mật khẩu không được để trống")
    @Size(min = 8, max = 32, message = "Mật khẩu phải từ 8-32 ký tự")
    @Pattern(regexp = "^\\S+$", message = "Mật khẩu không được phép có khoảng trắng")
    private String plainPassword;

    @NotBlank(message = "Xác nhận mật khẩu không được để trống")
    @Size(min = 8, max = 32, message = "Mật khẩu phải từ 8-32 ký tự")
    @Pattern(regexp = "^\\S+$", message = "Mật khẩu không được phép có khoảng trắng")
    private String confirmPassword;

    @NotBlank(message = "Tên người dùng không được để trống")
    private String username;

    @NotBlank
    @Pattern(regexp = "^LOCAL$", message = "Biểu mẫu đăng ký chỉ hỗ trợ LOCAL")
    private String loginMethod;

    public void setEmail(String email) {
        this.email = email == null ? null : EmailNormalizer.normalize(email);
    }
}
