package com.file.demo.config;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Dict;
import cn.hutool.setting.yaml.YamlUtil;
import com.file.demo.service.ValueValidator;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import lombok.Getter;

public class FieldMappingConfigManager {

    /**
     * 获取默认的字段映射配置
     */
    public static List<FieldMappingConfig> getDefaultConfigs() {
        return new ArrayList<>(Arrays.asList(
                new FieldMappingConfig("instZone")
                        .headerKeys("instZone", "数据中心", "zone", "区域", "INSTZONE", "inst_zone", "INST_ZONE", "Zone", "数据中心名称")
                        .titleName("数据中心")
                        .priority(0)
                        .required(true)
                        .description("数据中心")
                        .validator(ValueValidator.NOT_EMPTY),

                new FieldMappingConfig("ip")
                        .headerKeys("ip", "IP", "IP地址", "主机IP", "服务器IP", "IP_ADDRESS", "address", "server_ip")
                        .titleName("IP地址")
                        .priority(1)
                        .required(true)
                        .description("IP地址")
                        .validator(ValueValidator.IP_VALIDATOR),

                new FieldMappingConfig("hostName")
                        .headerKeys("hostName", "主机名", "host", "HOSTNAME", "服务器名称", "host_name", "服务器名", "设备名称")
                        .titleName("主机名")
                        .priority(2)
                        .description("主机名")
                        .validator(ValueValidator.HOSTNAME_VALIDATOR),

                new FieldMappingConfig("type")
                        .headerKeys("type", "类型", "TYPE", "设备类型", "server_type", "machine_type", "设备种类")
                        .titleName("类型")
                        .priority(3)
                        .defaultValue("unknown")
                        .description("设备类型")
        ));
    }

    /**
     * 从Map创建配置（简化方式）
     */
    public static List<FieldMappingConfig> fromMap(Map<String, List<String>> mapping) {
        List<FieldMappingConfig> configs = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : mapping.entrySet()) {
            configs.add(new FieldMappingConfig(entry.getKey(), entry.getValue()));
        }
        return configs;
    }

    /**
     * 从YAML配置文件加载配置，支持classpath资源路径或文件路径
     */
    public static List<FieldMappingConfig> loadFromConfig(String configPath) {
        if (configPath == null || configPath.trim().isEmpty()) {
            return getDefaultConfigs();
        }

        InputStream inputStream = FieldMappingConfigManager.class.getClassLoader()
                .getResourceAsStream(configPath);
        if (inputStream == null && FileUtil.exist(configPath)) {
            inputStream = FileUtil.getInputStream(configPath);
        }
        if (inputStream == null) {
            throw new IllegalArgumentException("配置文件不存在: " + configPath);
        }

        Dict root;
        try (InputStream stream = inputStream) {
            root = YamlUtil.load(stream, Dict.class);
        } catch (IOException e) {
            throw new IllegalArgumentException("读取配置文件失败: " + configPath, e);
        }
        Object mappings = root == null ? null : root.get("fieldMappings");
        if (!(mappings instanceof List)) {
            throw new IllegalArgumentException("配置文件缺少 fieldMappings 列表: " + configPath);
        }

        List<FieldMappingConfig> configs = new ArrayList<>();
        for (Object item : (List<?>) mappings) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> map = (Map<?, ?>) item;
            String targetField = Convert.toStr(map.get("targetField"), "");
            if (targetField.isEmpty()) {
                continue;
            }

            FieldMappingConfig config = new FieldMappingConfig(targetField);
            Object keys = map.get("headerKeys");
            if (keys instanceof List) {
                config.headerKeys(((List<?>) keys).stream()
                        .map(key -> Convert.toStr(key, ""))
                        .toArray(String[]::new));
            }
            config.required(Convert.toBool(map.get("required"), false));
            config.defaultValue(Convert.toStr(map.get("defaultValue"), ""));
            config.description(Convert.toStr(map.get("description"), ""));
            config.titleName(Convert.toStr(map.get("titleName"), targetField));
            config.priority(Convert.toInt(map.get("priorityNumber"), configs.size()));
            config.validator(resolveValidator(Convert.toStr(map.get("validator"), null)));
            configs.add(config);
        }

        if (configs.isEmpty()) {
            throw new IllegalArgumentException("配置文件中未找到任何 fieldMappings: " + configPath);
        }
        configs.sort(Comparator.comparingInt(FieldMappingConfig::getPriorityNumber));
        return configs;
    }

    private static ValueValidator resolveValidator(String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        switch (name.trim()) {
            case "NOT_EMPTY":
                return ValueValidator.NOT_EMPTY;
            case "IP_VALIDATOR":
                return ValueValidator.IP_VALIDATOR;
            case "HOSTNAME_VALIDATOR":
                return ValueValidator.HOSTNAME_VALIDATOR;
            default:
                throw new IllegalArgumentException("未知的校验器: " + name);
        }
    }

    /**
     * 构建表头映射索引
     * @param headers Excel表头数组
     * @param configs 字段映射配置
     * @return 映射结果，包含字段索引映射和未匹配的表头
     */
    public static MappingResult buildHeaderMapping(String[] headers, List<FieldMappingConfig> configs) {
        Map<String, Integer> fieldIndexMap = new LinkedHashMap<>();
        Map<Integer, String> unmatchedHeaders = new LinkedHashMap<>();

        // 记录已匹配的索引，防止重复匹配
        Set<Integer> matchedIndexes = new HashSet<>();

        // 先匹配所有配置的字段
        for (FieldMappingConfig config : configs) {
            boolean matched = false;
            List<String> headerKeys = config.getHeaderKeys() == null
                    ? Collections.emptyList() : config.getHeaderKeys();

            for (String key : headerKeys) {
                for (int i = 0; i < headers.length; i++) {
                    // 如果这个索引已经匹配过，跳过
                    if (matchedIndexes.contains(i)) {
                        continue;
                    }

                    String header = headers[i];
                    if (header != null && key != null &&
                            header.trim().equalsIgnoreCase(key.trim())) {
                        fieldIndexMap.put(config.getTargetField(), i);
                        matchedIndexes.add(i);
                        matched = true;
                        break;
                    }
                }

                if (matched) {
                    break;
                }
            }

            // 必填字段检查
            if (config.isRequired() && !matched) {
                throw new IllegalArgumentException(
                        String.format("必填字段[%s]未找到对应的表头，期望名称: %s，实际表头: %s",
                                config.getTargetField(), headerKeys, Arrays.toString(headers)));
            }
        }

        // 收集未匹配的表头（保持列顺序）
        for (int i = 0; i < headers.length; i++) {
            if (!matchedIndexes.contains(i) && headers[i] != null) {
                unmatchedHeaders.put(i, headers[i].trim());
            }
        }

        return new MappingResult(fieldIndexMap, unmatchedHeaders);
    }

    /**
     * 映射结果
     */
    @Getter
    public static class MappingResult {
        // 字段名 -> 列索引
        private final Map<String, Integer> fieldIndexMap;
        // 未匹配的列索引 -> 表头名称
        private final Map<Integer, String> unmatchedHeaders;

        public MappingResult(Map<String, Integer> fieldIndexMap, Map<Integer, String> unmatchedHeaders) {
            this.fieldIndexMap = fieldIndexMap;
            this.unmatchedHeaders = unmatchedHeaders;
        }
    }
}
