package org.roboyggdrasil.core;

/** 路径相对于清单的源目录，以 / 分隔。版本可用内容摘要或不可变修订。 */
public record FileRef(String path, String version) {
    public FileRef {
        if (path == null || path.isBlank() || path.contains("\\") || path.contains(":")
                || path.indexOf('\0') >= 0 || version == null || version.isBlank()) {
            throw new IllegalArgumentException("需要相对路径与文件版本");
        }
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new IllegalArgumentException("相对路径含空段或目录跳转");
            }
        }
    }
}
