package top.egon.cola.tianshi.zongren.common;

import java.util.List;

public record ZongrenPageData<T>(
        List<T> records,
        long total,
        int pageNo,
        int pageSize
) {
}
