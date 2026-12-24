/**
 * Copyright (c) 2019 联智合创 All rights reserved.
 *
 * http://www.witlinked.com
 *
 * 版权所有，侵权必究！
 */

package com.itxinfei.logistics.utils;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Exception工具类
 *
 * @author itxinfei
 */
public class ExceptionUtils {

    private ExceptionUtils() {
    }

    /**
     * 获取异常堆栈字符串
     * @param ex  异常
     * @return    异常堆栈文本；ex 为 null 时返回空串
     */
    public static String getErrorStackTrace(Exception ex) {
        if (ex == null) {
            return "";
        }
        StringWriter sw = new StringWriter();
        try (PrintWriter pw = new PrintWriter(sw, true)) {
            ex.printStackTrace(pw);
        }
        return sw.toString();
    }
}
