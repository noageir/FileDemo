package com.file.demo.util;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.text.csv.CsvData;
import cn.hutool.core.text.csv.CsvReader;
import cn.hutool.core.text.csv.CsvRow;
import cn.hutool.core.text.csv.CsvUtil;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.poi.excel.ExcelReader;
import cn.hutool.poi.excel.ExcelUtil;
import com.file.demo.config.FieldMappingConfig;
import com.file.demo.config.FieldMappingConfigManager;
import com.file.demo.dto.ExcelContext;
import com.file.demo.dto.FileInfo;
import com.file.demo.dto.ParamInfo;
import com.file.demo.dto.ValidationResult;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class FileReaderUtil {

    /** 固定字段占用的列数：instZone、ip、hostName、type */
    private static final int FIXED_FIELD_COUNT = 4;

    /**
     * 读取文件
     */
    public static List<FileInfo> read(String filePath, int titleIndex) {
        validateTitleIndex(titleIndex);
        String extName = FileUtil.extName(filePath).toLowerCase();

        switch (extName) {
            case "csv":
                return readCsv(filePath, titleIndex);
            case "xlsx":
            case "xls":
                return readExcel(filePath, titleIndex);
            default:
                return new ArrayList<>();
        }
    }

    /**
     * 批量读取文件
     */
    public static List<FileInfo> readFiles(int titleIndex, List<String> filePaths) {
        List<FileInfo> allResults = new ArrayList<>();
        for (String filePath : filePaths) {
            try {
                allResults.addAll(read(filePath, titleIndex));
            } catch (Exception e) {
                log.error("读取文件:[{}] 失败, 失败原因：{}", filePath, e.getMessage(), e);
            }
        }
        return allResults;
    }

    /**
     * 读取目录下所有匹配文件，pattern 为文件名正则表达式
     */
    public static List<FileInfo> readFilesInDir(String dirPath, String pattern, int titleIndex) {
        List<FileInfo> allResults = new ArrayList<>();
        List<File> files = FileUtil.loopFiles(dirPath, file -> file.getName().matches(pattern));

        for (File file : files) {
            try {
                allResults.addAll(read(file.getAbsolutePath(), titleIndex));
            } catch (Exception e) {
                log.error("读取文件:[{}] 失败, 失败原因：{}", file.getAbsolutePath(), e.getMessage(), e);
            }
        }
        return allResults;
    }

    /**
     * 读取文件-CSV
     */
    private static List<FileInfo> readCsv(String filePath, int titleIndex) {
        List<FileInfo> result = new ArrayList<>();

        CsvReader reader = CsvUtil.getReader();
        File file = FileUtil.file(filePath);
        CsvData data = reader.read(file, CharsetUtil.CHARSET_UTF_8);
        String fileName = file.getName();
        String extensionName = StrUtil.subAfter(fileName, ".", true);

        List<CsvRow> rows = data.getRows();
        if (rows.isEmpty()) {
            return result;
        }

        // 第一行是标题
        List<String> headers = rows.get(0).getRawList();
        if (headers.size() < titleIndex) {
            throw new IllegalArgumentException(String.format(
                    "CSV 表头列数[%d]小于动态列起始索引[%d]: %s", headers.size(), titleIndex, filePath));
        }

        // 从第二行开始读取数据
        for (int i = 1; i < rows.size(); i++) {
            List<String> fields = rows.get(i).getRawList();
            if (fields.isEmpty()) {
                continue;
            }

            FileInfo fileInfo = new FileInfo();
            fillFixedFields(fileInfo, fields);
            fileInfo.setFileName(fileName);
            fileInfo.setExtensionName(extensionName);

            List<ParamInfo> paramInfos = new ArrayList<>();
            for (int j = titleIndex; j < headers.size() && j < fields.size(); j++) {
                paramInfos.add(new ParamInfo(Convert.toStr(headers.get(j), ""), cellValue(fields, j)));
            }
            fileInfo.setParamInfo(paramInfos);
            result.add(fileInfo);
        }

        return result;
    }

    /**
     * 读取文件-Excel
     */
    private static List<FileInfo> readExcel(String filePath, int titleIndex) {
        List<FileInfo> result = new ArrayList<>();

        File file = FileUtil.file(filePath);
        String fileName = file.getName();
        String extensionName = StrUtil.subAfter(fileName, ".", true);

        try (ExcelReader reader = ExcelUtil.getReader(file)) {
            int sheetCount = reader.getSheetCount();
            for (int sheetIndex = 0; sheetIndex < sheetCount; sheetIndex++) {
                reader.setSheet(sheetIndex);

                List<Object> headerList = reader.readRow(0);
                if (headerList == null || headerList.isEmpty()) {
                    log.warn("Excel 文件[{}]第[{}]个工作表为空，跳过", fileName, sheetIndex + 1);
                    continue;
                }
                if (headerList.size() < titleIndex) {
                    log.warn("Excel 文件[{}]第[{}]个工作表列数[{}]小于动态列起始索引[{}]，跳过",
                            fileName, sheetIndex + 1, headerList.size(), titleIndex);
                    continue;
                }

                int rowCount = reader.getRowCount();
                for (int rowIndex = 1; rowIndex < rowCount; rowIndex++) {
                    List<Object> row = reader.readRow(rowIndex);
                    if (row == null || row.isEmpty()) {
                        continue;
                    }

                    FileInfo fileInfo = new FileInfo();
                    fillFixedFields(fileInfo, row);
                    fileInfo.setFileName(fileName);
                    fileInfo.setExtensionName(extensionName);

                    List<ParamInfo> paramInfos = new ArrayList<>();
                    for (int x = titleIndex; x < headerList.size() && x < row.size(); x++) {
                        paramInfos.add(new ParamInfo(Convert.toStr(headerList.get(x), ""), cellValue(row, x)));
                    }
                    fileInfo.setParamInfo(paramInfos);
                    result.add(fileInfo);
                }
            }
        }
        return result;
    }

    /**
     * 读取大型Excel文件（节省内存）
     */
    public static List<FileInfo> readLargeExcelOptimized(String filePath, int titleIndex) {
        validateTitleIndex(titleIndex);
        List<FileInfo> result = new ArrayList<>();
        final String[][] headers = {null};

        String fileName = FileUtil.getName(filePath);
        String extensionName = FileUtil.extName(fileName);

        ExcelUtil.readBySax(filePath, -1, (sheetIndex, rowIndex, rowList) -> {
            if (rowIndex == 0) {
                headers[0] = CollUtil.isEmpty(rowList) ? null : rowList.stream()
                        .map(obj -> Convert.toStr(obj, ""))
                        .toArray(String[]::new);
            } else if (headers[0] != null) {
                FileInfo fileInfo = createFileInfo(rowList, headers[0], titleIndex, fileName, extensionName);
                if (fileInfo != null) {
                    result.add(fileInfo);
                }
            }
        });

        return result;
    }

    private static FileInfo createFileInfo(List<Object> rowList, String[] headers, int titleIndex,
                                           String fileName, String extensionName) {
        if (CollUtil.isEmpty(rowList)) {
            return null;
        }

        FileInfo fileInfo = new FileInfo();
        fillFixedFields(fileInfo, rowList);
        fileInfo.setFileName(fileName);
        fileInfo.setExtensionName(extensionName);

        List<ParamInfo> paramInfos = new ArrayList<>();
        for (int i = titleIndex; i < headers.length && i < rowList.size(); i++) {
            paramInfos.add(new ParamInfo(headers[i], cellValue(rowList, i)));
        }
        fileInfo.setParamInfo(paramInfos);

        return fileInfo;
    }

    /**
     * 读取大型Excel文件（配置化版本）
     */
    public static List<FileInfo> readLargeExcel(String filePath, List<FieldMappingConfig> fieldConfigs) {
        Objects.requireNonNull(filePath, "文件路径不能为空");
        Objects.requireNonNull(fieldConfigs, "字段配置不能为空");

        if (!FileUtil.exist(filePath)) {
            throw new IllegalArgumentException("文件不存在: " + filePath);
        }

        List<FileInfo> result = new ArrayList<>();
        String fileName = FileUtil.getName(filePath);
        String extensionName = FileUtil.extName(fileName);

        try {
            ExcelUtil.readBySax(FileUtil.file(filePath), -1, (sheetIndex, rowIndex, rowList) -> {
                if (rowIndex == 0) {
                    processHeaders(rowList, fieldConfigs, fileName, extensionName);
                } else if (rowIndex > 0 && !CollUtil.isEmpty(rowList)) {
                    FileInfo fileInfo = processDataRow(rowList, fileName, extensionName);
                    if (fileInfo != null) {
                        result.add(fileInfo);
                    }
                }
            });
        } finally {
            ExcelContext.clear();
        }

        return result;
    }

    /**
     * 使用默认配置读取Excel
     */
    public static List<FileInfo> readLargeExcel(String filePath) {
        return readLargeExcel(filePath, FieldMappingConfigManager.getDefaultConfigs());
    }

    private static FileInfo processDataRow(List<Object> rowList, String fileName, String extensionName) {
        ExcelContext context = ExcelContext.getContext();
        if (context.getHeaders() == null) {
            log.warn("Excel上下文未初始化，跳过数据行处理");
            return null;
        }

        FileInfo fileInfo = new FileInfo();
        fileInfo.setFileName(fileName);
        fileInfo.setExtensionName(extensionName);

        Map<String, Integer> fieldIndexMap = context.getFieldIndexMap();
        List<FieldMappingConfig> fieldConfigs = context.getFieldConfigs();

        for (FieldMappingConfig config : fieldConfigs) {
            Integer columnIndex = fieldIndexMap.get(config.getTargetField());
            String value = columnIndex != null && columnIndex < rowList.size()
                    ? cellValue(rowList, columnIndex)
                    : config.getDefaultValue();

            if (config.isRequired() && (value == null || value.trim().isEmpty())) {
                throw new IllegalArgumentException(
                        String.format("必填字段[%s]为空，校验失败", config.getTargetField()));
            }

            if (config.getValidator() != null) {
                String headerKey = columnIndex != null && columnIndex < context.getHeaders().length
                        ? context.getHeaders()[columnIndex]
                        : config.getTargetField();
                ValidationResult validationResult =
                        config.getValidator().validate(value, config.getTargetField(), headerKey);
                if (!validationResult.isValid()) {
                    log.warn("字段[{}]校验失败: {}", config.getTargetField(), validationResult.getMessage());
                }
                if (validationResult.hasCorrectedValue()) {
                    value = validationResult.getCorrectedValue();
                }
            }

            setFieldValue(fileInfo, config.getTargetField(), value);
        }

        List<ParamInfo> paramInfos = new ArrayList<>();
        Map<Integer, String> unmatchedHeaders = context.getUnmatchedHeaders();
        for (Map.Entry<Integer, String> entry : unmatchedHeaders.entrySet()) {
            Integer columnIndex = entry.getKey();
            if (columnIndex < rowList.size()) {
                paramInfos.add(new ParamInfo(entry.getValue(), cellValue(rowList, columnIndex)));
            }
        }
        fileInfo.setParamInfo(paramInfos);

        return fileInfo;
    }

    private static void setFieldValue(FileInfo fileInfo, String fieldName, String value) {
        switch (fieldName) {
            case "instZone":
                fileInfo.setInstZone(value);
                break;
            case "ip":
                fileInfo.setIp(value);
                break;
            case "hostName":
                fileInfo.setHostName(value);
                break;
            case "type":
                fileInfo.setType(value);
                break;
            default:
                log.warn("未找到字段[{}]，跳过设置", fieldName);
        }
    }

    /**
     * 通过ThreadLocal在不同行之间传递映射关系
     */
    private static void processHeaders(List<Object> rowList, List<FieldMappingConfig> fieldConfigs,
                                       String fileName, String extensionName) {
        ExcelContext context = ExcelContext.getContext();
        context.setHeaders(null);
        if (CollUtil.isEmpty(rowList)) {
            return;
        }

        String[] headers = rowList.stream()
                .map(obj -> Convert.toStr(obj, ""))
                .toArray(String[]::new);

        FieldMappingConfigManager.MappingResult mappingResult =
                FieldMappingConfigManager.buildHeaderMapping(headers, fieldConfigs);

        context.setHeaders(headers);
        context.setFieldIndexMap(mappingResult.getFieldIndexMap());
        context.setUnmatchedHeaders(mappingResult.getUnmatchedHeaders());
        context.setFieldConfigs(fieldConfigs);
        context.setFileName(fileName);
        context.setExtensionName(extensionName);
    }

    private static void validateTitleIndex(int titleIndex) {
        if (titleIndex < FIXED_FIELD_COUNT) {
            throw new IllegalArgumentException("动态列起始索引不能小于固定列数[" + FIXED_FIELD_COUNT + "]: " + titleIndex);
        }
    }

    private static void fillFixedFields(FileInfo fileInfo, List<?> row) {
        fileInfo.setInstZone(cellValue(row, 0));
        fileInfo.setIp(cellValue(row, 1));
        fileInfo.setHostName(cellValue(row, 2));
        fileInfo.setType(cellValue(row, 3));
    }

    private static String cellValue(List<?> row, int index) {
        if (row == null || index >= row.size()) {
            return "";
        }
        return Convert.toStr(row.get(index), "");
    }
}
