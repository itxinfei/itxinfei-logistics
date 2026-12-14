package com.itxinfei.logistics.auth.service.v1;

import com.itxinfei.logistics.auth.common.v1.HealthVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 服务健康聚合单测：只探测 itxinfei-logistics-* 前缀、按服务名排序、关键字过滤、
 * 无实例 DOWN、任一实例 /actuator/health UP 即 UP（超时/异常/非 UP 体均 DOWN）、实例串拼接。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("服务健康聚合")
class HealthServiceTest {

    @Mock
    private DiscoveryClient discoveryClient;

    private HealthService service;
    private HttpClient httpClient;

    @BeforeEach
    void setUp() {
        service = new HealthService(discoveryClient);
        httpClient = mock(HttpClient.class);
        ReflectionTestUtils.setField(service, "httpClient", httpClient);
    }

    private ServiceInstance instance(String host, int port) {
        ServiceInstance i = mock(ServiceInstance.class);
        when(i.getHost()).thenReturn(host);
        when(i.getPort()).thenReturn(port);
        return i;
    }

    private HttpResponse<String> healthResp(int status, String body) {
        HttpResponse<String> r = mock(HttpResponse.class);
        when(r.statusCode()).thenReturn(status);
        when(r.body()).thenReturn(body);
        return r;
    }

    @Test
    @DisplayName("list：仅 logistics 前缀服务，按名排序；UP/DOWN 判定与实例串")
    void testListFiltersSortsAndProbes() throws Exception {
        ServiceInstance auth = instance("10.0.0.1", 9000);
        ServiceInstance oms = instance("10.0.0.2", 8186);
        when(discoveryClient.getServices())
                .thenReturn(List.of("other-svc", "itxinfei-logistics-oms", "itxinfei-logistics-auth"));
        when(discoveryClient.getInstances("itxinfei-logistics-oms")).thenReturn(List.of(oms));
        when(discoveryClient.getInstances("itxinfei-logistics-auth")).thenReturn(List.of(auth));
        doReturn(healthResp(200, "{\"status\":\"UP\"}")).when(httpClient).send(any(), any());

        List<HealthVO> list = service.list(null);

        assertEquals(2, list.size());
        assertEquals("itxinfei-logistics-auth", list.get(0).getServiceName()); // 排序
        assertEquals("UP", list.get(0).getStatus());
        assertEquals("10.0.0.1:9000", list.get(0).getInstanceList());
        assertTrue(list.get(0).getLatency() >= 0);
        verify(discoveryClient, never()).getInstances("other-svc");
    }

    @Test
    @DisplayName("list：无实例直接 DOWN，不发起 HTTP 探测")
    void testNoInstanceIsDown() throws Exception {
        when(discoveryClient.getServices()).thenReturn(List.of("itxinfei-logistics-base"));
        when(discoveryClient.getInstances("itxinfei-logistics-base")).thenReturn(List.of());

        HealthVO vo = service.list(null).get(0);

        assertEquals("DOWN", vo.getStatus());
        assertEquals("", vo.getInstanceList());
        assertNull(vo.getLatency());
        verify(httpClient, never()).send(any(), any());
    }

    @Test
    @DisplayName("list：关键字过滤服务名")
    void testKeywordFilter() throws Exception {
        ServiceInstance oms = instance("10.0.0.2", 8186);
        when(discoveryClient.getServices()).thenReturn(List.of("itxinfei-logistics-oms", "itxinfei-logistics-auth"));
        when(discoveryClient.getInstances("itxinfei-logistics-oms")).thenReturn(List.of(oms));
        when(discoveryClient.getInstances("itxinfei-logistics-auth")).thenReturn(List.of());
        doReturn(healthResp(200, "{\"status\":\"UP\"}")).when(httpClient).send(any(), any());

        assertEquals(1, service.list("om").size());
        assertEquals(0, service.list("zzz").size());
    }

    @Test
    @DisplayName("list：探测异常或响应体不含 UP → DOWN")
    void testProbeFailureAndNonUpBody() throws Exception {
        ServiceInstance bad = instance("10.0.0.3", 8187);
        when(discoveryClient.getServices()).thenReturn(List.of("itxinfei-logistics-work"));
        when(discoveryClient.getInstances("itxinfei-logistics-work")).thenReturn(List.of(bad));
        try {
            doThrow(new IOException("timeout")).doReturn(healthResp(500, "{\"status\":\"DOWN\"}"))
                    .when(httpClient).send(any(), any());
        } catch (Exception ignored) {
            // doThrow 声明的受检异常在此仅为编译期占位
        }

        assertEquals("DOWN", service.list(null).get(0).getStatus());
        assertEquals("DOWN", service.list(null).get(0).getStatus());
    }
}
