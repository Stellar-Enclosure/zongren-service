package top.egon.cola.tianshi.zongren.common;

public class ZongrenBizException extends RuntimeException {

    private final int status;
    private final String messageKey;
    private final Object[] messageArgs;

    public ZongrenBizException(int status, String messageKey, Object... messageArgs) {
        super(ZongrenI18n.translate("zh-CN", messageKey, messageArgs));
        this.status = status;
        this.messageKey = messageKey;
        this.messageArgs = messageArgs == null ? new Object[0] : messageArgs.clone();
    }

    public int getStatus() {
        return status;
    }

    public String getMessageKey() {
        return messageKey;
    }

    public Object[] getMessageArgs() {
        return messageArgs.clone();
    }

    public String localizedMessage(String acceptLanguage) {
        return ZongrenI18n.translate(acceptLanguage, messageKey, messageArgs);
    }
}
