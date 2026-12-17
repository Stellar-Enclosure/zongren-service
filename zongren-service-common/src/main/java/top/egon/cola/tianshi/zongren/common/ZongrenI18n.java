package top.egon.cola.tianshi.zongren.common;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;

public final class ZongrenI18n {

    private static final Map<String, String> ZH_CN = Map.ofEntries(
            Map.entry("msg.ok", "操作成功"),
            Map.entry("msg.otp_sent", "验证码已发送至邮箱"),
            Map.entry("msg.otp_sent_sms", "短信验证码已提交发送"),
            Map.entry("msg.password_reset", "密码已重置"),
            Map.entry("msg.phone_bound", "手机号已绑定"),
            Map.entry("msg.email_bound", "邮箱已绑定"),
            Map.entry("msg.registered", "注册成功"),
            Map.entry("msg.logged_in", "登录成功"),
            Map.entry("msg.refreshed", "令牌刷新成功"),
            Map.entry("msg.logged_out", "已退出登录"),
            Map.entry("msg.profile_updated", "个人资料已更新"),
            Map.entry("msg.device_revoked", "设备会话已下线"),
            Map.entry("msg.status_updated", "客户账号状态已更新"),
            Map.entry("msg.client_saved", "客户端应用配置已保存"),
            Map.entry("msg.session_revoked", "会话已强制吊销"),
            Map.entry("err.bad_request", "请求参数不合法"),
            Map.entry("err.invalid_email", "邮箱格式无效"),
            Map.entry("err.invalid_phone", "手机号格式无效"),
            Map.entry("err.otp_invalid", "验证码错误或已过期"),
            Map.entry("err.otp_cooldown", "验证码发送过于频繁，请稍后再试"),
            Map.entry("err.otp_delivery_failed", "验证码消息投递失败，请稍后重试"),
            Map.entry("err.email_already_registered", "该邮箱已注册，请直接登录"),
            Map.entry("err.phone_already_registered", "该手机号已注册，请直接登录"),
            Map.entry("err.email_already_bound", "该邮箱已被其他账号绑定"),
            Map.entry("err.phone_already_bound", "该手机号已被其他账号绑定"),
            Map.entry("err.invalid_credentials", "账号或密码错误"),
            Map.entry("err.password_not_configured", "当前账号未设置密码，请使用邮箱验证码登录"),
            Map.entry("err.password_too_short", "密码长度至少为 8 位"),
            Map.entry("err.customer_suspended", "当前账号已被冻结，请联系平台客服"),
            Map.entry("err.customer_not_found", "未找到指定客户账号"),
            Map.entry("err.token_missing", "缺少认证令牌"),
            Map.entry("err.token_invalid", "认证令牌无效或已过期"),
            Map.entry("err.session_revoked", "当前设备会话已失效或已被新设备挤下线，请重新登录"),
            Map.entry("err.refresh_replay", "刷新令牌已被使用或失效，当前设备会话已吊销"),
            Map.entry("err.client_not_found", "客户端应用不存在或已停用"),
            Map.entry("err.client_exists", "clientId 已存在"),
            Map.entry("err.redirect_uri_invalid", "redirect_uri 不在客户端白名单内"),
            Map.entry("err.pkce_required", "PKCE S256 code_challenge 不能为空"),
            Map.entry("err.device_not_found", "未找到指定设备会话"),
            Map.entry("err.session_not_found", "未找到指定会话"),
            Map.entry("err.staff_auth_required", "运营管理接口仅允许天权企业职员令牌访问"),
            Map.entry("err.internal_auth_required", "内部服务接口仅允许天权服务令牌访问"),
            Map.entry("err.customer_auth_required", "请先登录宗人客户账号"),
            Map.entry("err.forbidden", "当前账号缺少操作权限或超出数据权限范围")
    );

    private static final Map<String, String> EN_US = Map.ofEntries(
            Map.entry("msg.ok", "OK"),
            Map.entry("msg.otp_sent", "Verification code sent to your email"),
            Map.entry("msg.otp_sent_sms", "SMS verification code dispatched"),
            Map.entry("msg.password_reset", "Password has been reset"),
            Map.entry("msg.phone_bound", "Phone number bound successfully"),
            Map.entry("msg.email_bound", "Email bound successfully"),
            Map.entry("msg.registered", "Account registered successfully"),
            Map.entry("msg.logged_in", "Signed in successfully"),
            Map.entry("msg.refreshed", "Token refreshed successfully"),
            Map.entry("msg.logged_out", "Signed out successfully"),
            Map.entry("msg.profile_updated", "Profile updated successfully"),
            Map.entry("msg.device_revoked", "Device session revoked"),
            Map.entry("msg.status_updated", "Customer status updated"),
            Map.entry("msg.client_saved", "Client application saved"),
            Map.entry("msg.session_revoked", "Session revoked"),
            Map.entry("err.bad_request", "Invalid request parameters"),
            Map.entry("err.invalid_email", "Invalid email address"),
            Map.entry("err.invalid_phone", "Invalid phone number"),
            Map.entry("err.otp_invalid", "Verification code is invalid or expired"),
            Map.entry("err.otp_cooldown", "Verification code requested too frequently, please retry later"),
            Map.entry("err.otp_delivery_failed", "Failed to deliver verification code, please retry later"),
            Map.entry("err.email_already_registered", "Email is already registered, please sign in"),
            Map.entry("err.phone_already_registered", "Phone number is already registered, please sign in"),
            Map.entry("err.email_already_bound", "Email is already bound to another account"),
            Map.entry("err.phone_already_bound", "Phone number is already bound to another account"),
            Map.entry("err.invalid_credentials", "Invalid credentials"),
            Map.entry("err.password_not_configured", "Password is not configured for this account; please sign in with Email OTP"),
            Map.entry("err.password_too_short", "Password must be at least 8 characters"),
            Map.entry("err.customer_suspended", "Customer account is suspended"),
            Map.entry("err.customer_not_found", "Customer account not found"),
            Map.entry("err.token_missing", "Missing authentication token"),
            Map.entry("err.token_invalid", "Authentication token is invalid or expired"),
            Map.entry("err.session_revoked", "Device session has expired or was evicted by a newer device"),
            Map.entry("err.refresh_replay", "Refresh token replay detected; device session revoked"),
            Map.entry("err.client_not_found", "Client application not found or inactive"),
            Map.entry("err.client_exists", "Client ID already exists"),
            Map.entry("err.redirect_uri_invalid", "redirect_uri is not allowed for this client"),
            Map.entry("err.pkce_required", "PKCE S256 code_challenge is required"),
            Map.entry("err.device_not_found", "Device session not found"),
            Map.entry("err.session_not_found", "Session not found"),
            Map.entry("err.staff_auth_required", "Admin API requires a valid Tianquan workforce staff JWT"),
            Map.entry("err.internal_auth_required", "Internal API requires a valid Tianquan M2M service JWT"),
            Map.entry("err.customer_auth_required", "Valid Zongren customer authentication is required"),
            Map.entry("err.forbidden", "Access denied by RBAC3 permission or data scope")
    );

    private ZongrenI18n() {
    }

    public static String resolveLocale(String acceptLanguage) {
        if (acceptLanguage == null || acceptLanguage.isBlank()) {
            return "zh-CN";
        }
        String primary = acceptLanguage.split(",")[0].trim().toLowerCase(Locale.ROOT);
        if (primary.startsWith("en")) {
            return "en-US";
        }
        return "zh-CN";
    }

    public static boolean isEnglish(String acceptLanguage) {
        return "en-US".equals(resolveLocale(acceptLanguage));
    }

    public static String translate(String acceptLanguage, String key, Object... args) {
        if (key == null || key.isBlank()) {
            return isEnglish(acceptLanguage) ? "OK" : "操作成功";
        }
        Map<String, String> catalog = isEnglish(acceptLanguage) ? EN_US : ZH_CN;
        String template = catalog.getOrDefault(key, key);
        if (args == null || args.length == 0) {
            return template;
        }
        return MessageFormat.format(template, args);
    }
}
