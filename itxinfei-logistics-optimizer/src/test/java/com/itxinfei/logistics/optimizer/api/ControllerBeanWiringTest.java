package com.itxinfei.logistics.optimizer.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;

import java.lang.reflect.Constructor;
import java.lang.reflect.Parameter;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 控制器依赖装配回归测试（2026-12-31 事故留档）。
 *
 * <p>背景：{@code TerminalRouteApplicationService} 曾漏写 {@code @Service}，
 * 而单测都直接 {@code new} 出来，25 例全绿却让 optimizer 整个启动失败
 * （{@code LoadPlanController} 构造注入报 No qualifying bean）。
 * 本测试按控制器构造参数逐个核对「依赖类型自身是否带 Spring 组件注解」，
 * 不启动上下文、不连 nacos/mysql，补上单测覆盖不到的装配空档。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
class ControllerBeanWiringTest {

    @Test
    @DisplayName("LoadPlanController 的每个构造依赖都自带 Spring 组件注解")
    void loadPlanControllerDependenciesAreComponents() {
        assertThat(controllerDependenciesAreComponents(LoadPlanController.class))
                .as("控制器构造依赖缺组件注解时，服务启动会报 No qualifying bean")
                .isEmpty();
    }

    @Test
    @DisplayName("EngineController 的每个构造依赖都自带 Spring 组件注解")
    void engineControllerDependenciesAreComponents() {
        assertThat(controllerDependenciesAreComponents(EngineController.class))
                .as("控制器构造依赖缺组件注解时，服务启动会报 No qualifying bean")
                .isEmpty();
    }

    /** 返回缺组件注解的依赖类型名列表；空列表表示全部可装配。 */
    static java.util.List<String> controllerDependenciesAreComponents(Class<?> controller) {
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (Constructor<?> constructor : controller.getDeclaredConstructors()) {
            for (Parameter parameter : constructor.getParameters()) {
                Class<?> dependency = parameter.getType();
                if (!hasComponentAnnotation(dependency)) {
                    missing.add(dependency.getName());
                }
            }
        }
        return missing;
    }

    private static boolean hasComponentAnnotation(Class<?> type) {
        return type.isAnnotationPresent(Service.class)
                || type.isAnnotationPresent(Component.class)
                || type.isAnnotationPresent(Repository.class)
                || type.isAnnotationPresent(org.springframework.stereotype.Controller.class)
                || type.isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class);
    }
}
