package com.itxinfei.logistics.common.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 错误码常量单测。
 */
@DisplayName("错误码常量")
class ErrorCodeTest {

    @Test
    @DisplayName("ONTHEWAY = 400")
    void onTheWay() {
        assertEquals(400, ErrorCode.ONTHEWAY);
    }
}
