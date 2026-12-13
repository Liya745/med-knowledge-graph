package com.medkg.busi.collection.registry;

import java.nio.file.Path;

/** 通过文件校验后的注册信息，模块名由部署目录推导。 */
public record CollectorManifest(Source source, Collector collector, String module, byte[] hash, Path root) {
    /** 来源编码、名称、主页及可选的许可说明地址。 */
    public record Source(String code, String name, String homepageUrl, String termsUrl) {
    }

    /** 全局编码、显示名称、发布版本及自动采集范围。 */
    public record Collector(String code, String name, String version, String description) {
    }
}
