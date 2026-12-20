package com.aicreationcredits.exception;

import com.aicreationcredits.utils.IdUtils;

// 业务拒绝由统一异常处理返回，确保多步写入在校验不通过时回滚。
public class CommunityException extends RuntimeException {
    public CommunityException(String message) {
        super(message);
    }

    public static void require(boolean condition, String message) {
        if (!condition) throw new CommunityException(message);
    }

    public static long id(String value) {
        Long id = IdUtils.parsePositiveId(value);
        if (id == null) throw new CommunityException("编号无效");
        return id;
    }
}
