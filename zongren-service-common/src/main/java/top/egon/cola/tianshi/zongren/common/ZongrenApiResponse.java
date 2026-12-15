package top.egon.cola.tianshi.zongren.common;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ZongrenApiResponse<T>(
        boolean success,
        int code,
        String message,
        T data
) {
    public static <T> ZongrenApiResponse<T> ok(T data) {
        return new ZongrenApiResponse<>(true, 200, "OK", data);
    }

    public static <T> ZongrenApiResponse<T> ok(String message, T data) {
        return new ZongrenApiResponse<>(true, 200, message, data);
    }

    public static <T> ZongrenApiResponse<T> fail(int code, String message) {
        return new ZongrenApiResponse<>(false, code, message, null);
    }
}
