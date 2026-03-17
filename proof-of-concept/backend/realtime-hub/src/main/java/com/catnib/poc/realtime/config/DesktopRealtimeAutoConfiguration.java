package com.catnib.poc.realtime.config;

import com.catnib.poc.common.DesktopCondition;
import com.catnib.poc.common.desktop.DesktopModule;
import com.catnib.poc.common.desktop.ModulePrefixedBeanNameGenerator;
import com.catnib.poc.realtime.RealtimeHubApplication;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.FilterType;

/** Desktop-bundle registration for realtime-hub. */
@AutoConfiguration
@Conditional(DesktopCondition.class)
@DesktopModule(
    moduleId = "realtime",
    componentScanBasePackages = {"com.catnib.poc.realtime"},
    excludedApplicationClasses = {RealtimeHubApplication.class})
@ComponentScan(
    nameGenerator = ModulePrefixedBeanNameGenerator.class,
    basePackages = {"com.catnib.poc.realtime"},
    excludeFilters =
        @ComponentScan.Filter(
            type = FilterType.ASSIGNABLE_TYPE,
            classes = {RealtimeHubApplication.class, DesktopRealtimeAutoConfiguration.class}))
public class DesktopRealtimeAutoConfiguration {}
