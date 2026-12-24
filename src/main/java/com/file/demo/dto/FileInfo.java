package com.file.demo.dto;

import java.util.List;
import lombok.Data;

@Data
public class FileInfo {
    /**
     * 数据中心
     */
    private String instZone;

    /**
     * IP地址
     */
    private String ip;

    /**
     * 主机名
     */
    private String hostName;

    /**
     * 类型
     */
    private String type;

    /**
     * 参数集
     */
    private List<ParamInfo> paramInfo;

    /**
     * 文件名
     */
    private String fileName;

    /**
     * 扩展名
     */
    private String extensionName;

}
