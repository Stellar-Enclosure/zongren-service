package top.egon.cola.tianshi.zongren.common;

public class ZongrenOAuth2Exception extends RuntimeException {

    private final int status;
    private final String error;
    private final String errorDescription;

    public ZongrenOAuth2Exception(int status, String error, String errorDescription) {
        super(errorDescription);
        this.status = status;
        this.error = error;
        this.errorDescription = errorDescription;
    }

    public int getStatus() {
        return status;
    }

    public String getError() {
        return error;
    }

    public String getErrorDescription() {
        return errorDescription;
    }
}
