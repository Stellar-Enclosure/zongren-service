package top.egon.cola.tianshi.zongren.auth.starter;

public class ZongrenJwtVerificationException extends RuntimeException {

    private final String errorCode;
    private final String messageZh;
    private final String messageEn;
    private final int httpStatus;

    public ZongrenJwtVerificationException(String errorCode, String messageZh, String messageEn) {
        this(401, errorCode, messageZh, messageEn);
    }

    public ZongrenJwtVerificationException(int httpStatus, String errorCode, String messageZh, String messageEn) {
        super(messageEn);
        this.httpStatus = httpStatus;
        this.errorCode = errorCode;
        this.messageZh = messageZh;
        this.messageEn = messageEn;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getMessageZh() {
        return messageZh;
    }

    public String getMessageEn() {
        return messageEn;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
