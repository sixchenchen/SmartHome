package com.my.commonmodule.utils;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * 证书资源加载工具：统一处理 classpath 相对路径与 Linux 绝对路径。
 * <p>
 * 路径以 "/" 开头视为绝对路径（FileSystemResource），否则按 classpath 加载（ClassPathResource）。
 * 文件不存在时抛出 {@link IOException}，由调用方包装为语义异常。
 * </p>
 */
public final class CertResourceUtils {

    private CertResourceUtils() {}

    /**
     * 打开证书资源流。
     * <p>
     * 支持三种路径：
     * <ul>
     *   <li>Linux 绝对路径：以 "/" 开头（如 /opt/myapp/certs/iot-ca.crt）</li>
     *   <li>Windows 绝对路径：以盘符开头（如 D:/data/certs/iot-ca.crt）</li>
     *   <li>classpath 相对路径：其他（如 certs/iot-ca.crt）</li>
     * </ul>
     * </p>
     *
     * @param path 证书路径
     * @return InputStream 调用方负责关闭
     * @throws IOException 文件不存在或读取失败
     */
    public static InputStream openStream(String path) throws IOException {
        if (path == null || path.isBlank()) {
            throw new IOException("证书路径为空");
        }
        Resource resource = isAbsolutePath(path)
                ? new FileSystemResource(path)
                : new ClassPathResource(path);
        if (!resource.exists()) {
            throw new IOException("证书文件不存在: " + path
                    + " (resolved: " + resource.getDescription() + ")");
        }
        return resource.getInputStream();
    }

    /**
     * 判断路径是否为绝对路径（支持 Linux 和 Windows 盘符）。
     */
    public static boolean isAbsolutePath(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        // Linux 绝对路径
        if (path.startsWith("/")) {
            return true;
        }
        // Windows 盘符路径（如 D:/... 或 D:\...）
        return path.length() >= 3
                && Character.isLetter(path.charAt(0))
                && (path.charAt(1) == ':' )
                && (path.charAt(2) == '/' || path.charAt(2) == '\\');
    }
}
