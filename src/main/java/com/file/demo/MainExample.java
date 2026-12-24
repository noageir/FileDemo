package com.file.demo;

import com.file.demo.config.FieldMappingConfig;
import com.file.demo.config.FieldMappingConfigManager;
import com.file.demo.dto.FileInfo;
import com.file.demo.util.FileAnalysisUtil;
import com.file.demo.util.FileReaderUtil;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class MainExample {

    /** 固定列数：instZone、ip、hostName、type，其后为动态参数列 */
    public static final int FILE_INDEX_NUMBER = 4;

    public static void main(String[] args) {
        Instant start = Instant.now();

        String dataPath = args.length > 0 ? args[0] : "data";

        // 读取目录下所有CSV和Excel文件
        List<FileInfo> data = FileReaderUtil.readFilesInDir(dataPath, ".*\\.(csv|xlsx|xls)$", FILE_INDEX_NUMBER);
        List<FieldMappingConfig> fieldMappingConfigs = FieldMappingConfigManager.loadFromConfig("config.yml");

        Map<String, Object> resultInfoMap = FileAnalysisUtil.getStatistics(data);
        log.info("文件结果信息：{}", resultInfoMap);
        log.info("单文件最大动态参数个数：{}", FileAnalysisUtil.getMaxParamInfoSize(data));
        log.info("参数Key Title:{}", FileAnalysisUtil.getAllTitle(data, fieldMappingConfigs));

        Instant end = Instant.now();
        Duration duration = Duration.between(start, end);
        log.info("执行耗时: {} 秒 {} 毫秒", duration.getSeconds(), (duration.toMillis() % 1000));
    }
}
