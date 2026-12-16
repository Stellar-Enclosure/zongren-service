package top.egon.cola.tianshi.zongren.adapter.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import top.egon.cola.platform.tianquan.auth.starter.datascope.TianquanDataScopeAccessDeniedException;
import top.egon.cola.tianshi.zongren.common.ZongrenApiResponse;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;
import top.egon.cola.tianshi.zongren.common.ZongrenI18n;
import top.egon.cola.tianshi.zongren.common.ZongrenOAuth2Exception;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ZongrenGlobalExceptionHandler {

    @ExceptionHandler(ZongrenBizException.class)
    public ResponseEntity<ZongrenApiResponse<Void>> handleBizException(
            ZongrenBizException ex,
            HttpServletRequest request
    ) {
        String lang = request.getHeader(HttpHeaders.ACCEPT_LANGUAGE);
        return ResponseEntity.status(ex.getStatus())
                .body(ZongrenApiResponse.fail(ex.getStatus(), ex.localizedMessage(lang)));
    }

    @ExceptionHandler(ZongrenOAuth2Exception.class)
    public ResponseEntity<Map<String, Object>> handleOAuth2Exception(ZongrenOAuth2Exception ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", ex.getError());
        body.put("error_description", ex.getErrorDescription());
        return ResponseEntity.status(ex.getStatus())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(body);
    }

    @ExceptionHandler({TianquanDataScopeAccessDeniedException.class, AccessDeniedException.class})
    public ResponseEntity<ZongrenApiResponse<Void>> handleAccessDenied(
            AccessDeniedException ex,
            HttpServletRequest request
    ) {
        String lang = request.getHeader(HttpHeaders.ACCEPT_LANGUAGE);
        String msg = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : ZongrenI18n.translate(lang, "err.forbidden");
        return ResponseEntity.status(403)
                .body(ZongrenApiResponse.fail(403, msg));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, IllegalArgumentException.class})
    public ResponseEntity<ZongrenApiResponse<Void>> handleValidation(
            Exception ex,
            HttpServletRequest request
    ) {
        String lang = request.getHeader(HttpHeaders.ACCEPT_LANGUAGE);
        return ResponseEntity.badRequest()
                .body(ZongrenApiResponse.fail(400, ZongrenI18n.translate(lang, "err.bad_request")));
    }
}
