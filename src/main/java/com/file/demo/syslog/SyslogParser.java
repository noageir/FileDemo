package com.file.demo.syslog;


import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.Year;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;

/**
 * @author Noageir
 */

@Slf4j
public class SyslogParser {

    /** <PRI>MMM dd HH:mm:ss HOSTNAME PROCESS[PID]: MESSAGE */
    private static final Pattern HEADER = Pattern.compile(
        "^<\\d{1,3}>\\s*"                                          // PRI，RFC3164 为 0~191
            + "((?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)"     // 1 时间：月份枚举
            + "\\s+\\d{1,2}\\s+\\d{2}:\\d{2}:\\d{2})\\s+"                //    容忍 "Nov  9" 双空格
            + "([\\w.@\\-]+)\\s+"                                        // 2 主机名（FQDN/带 @ 的别名）
            + "([^\\s\\[\\]:]+)"                                         // 3 操作项：排除空白 [ ] :
            + "(?:\\[\\s*(\\d*)\\s*\\]?)?"                               // 4 PID：可缺失/可空/可缺右括号
            + "\\s*:\\s*"                                                // tag 与消息之间的冒号
            + "(.*)$"                                                    // 5 消息体
    );

    /** kubelet klog 前缀，作为「进程号等信息」 */
    private static final Pattern KLOG_PREFIX = Pattern.compile(
        "^([IWEF]\\d{4}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+\\d+\\s+[^\\s:]+:\\d+\\])\\s*"
    );

    private SyslogParser() {
    }

    /**
     * 把 "Nov 19 13:51:51" 格式化为 "yyyy-MM-dd HH:mm:ss"。
     * syslog 不含年份：先按当前年解析，若月份明显晚于当前月（相差超过 6 个月）则按上一年处理。
     */
    private static String formatTime(String raw) {
        try {
            int year = Year.now().getValue();
            SimpleDateFormat inputFormat = new SimpleDateFormat("yyyy MMM dd HH:mm:ss", Locale.ENGLISH);
            inputFormat.setLenient(false);
            Date date = inputFormat.parse(year + " " + raw.trim());

            Calendar parsed = Calendar.getInstance();
            parsed.setTime(date);
            Calendar now = Calendar.getInstance();
            if (parsed.get(Calendar.MONTH) - now.get(Calendar.MONTH) > 6) {
                inputFormat = new SimpleDateFormat("yyyy MMM dd HH:mm:ss", Locale.ENGLISH);
                inputFormat.setLenient(false);
                date = inputFormat.parse((year - 1) + " " + raw.trim());
            }
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH).format(date);
        } catch (ParseException e) {
            return raw;
        }
    }


    /**
     * 解析单行日志
     * @param line
     * @return
     */
    public static LogEntry parseLine(String line) {
        Matcher m = HEADER.matcher(line == null ? "" : line.trim());
        if (!m.matches()) {
            throw new IllegalArgumentException("日志格式不匹配: " + line);
        }
        String time = formatTime(m.group(1));
        String host = m.group(2);
        String operationItem = m.group(3);
        String pid = m.group(4);
        String message = m.group(5);

        // 进程号等信息：PID，或 kubelet 的 klog 前缀
        String processInfo = "-";
        Matcher km = KLOG_PREFIX.matcher(message);
        if (km.find()) {
            processInfo = km.group(1);
            message = message.substring(km.end()).trim();
        } else if (pid != null) {
            processInfo = pid;
        }

        // 操作描述：完整消息体（仅压缩多余空白），不丢弃任何内容
        String operation = message.replaceAll("\\s+", " ").trim();

        return new LogEntry(time, host, operationItem, processInfo, operation, new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
    }

    /**
     * 批量解析，跳过格式不匹配的行。
     */
    public static List<LogEntry> parseLines(List<String> lines) {
        List<LogEntry> result = new ArrayList<>();
        if (lines == null) {
            return result;
        }
        for (String line : lines) {
            try {
                result.add(parseLine(line));
            } catch (Exception e) {
                log.error("解析异常，异常原因：{}", e.getMessage(), e);
            }
        }
        return result;
    }

    /**
     * 6 个字段的解析结果。
     */
    public static final class LogEntry {
        private final String time;

        private final String host;

        private final String operationItem;

        private final String processInfo;

        private final String operation;

        private final String createTime;

        private LogEntry(String time, String host, String operationItem,
                         String processInfo, String operation, String createTime) {
            this.time = time;
            this.host = host;
            this.operationItem = operationItem;
            this.processInfo = processInfo;
            this.operation = operation;
            this.createTime = createTime;
        }

        public String getTime() {
            return time;
        }

        public String getHost() {
            return host;
        }

        public String getOperationItem() {
            return operationItem;
        }

        public String getProcessInfo() {
            return processInfo;
        }

        public String getOperation() {
            return operation;
        }

        public String getCreateTime() {
            return createTime;
        }

        @Override
        public String toString() {
            // 每个字段单独一行，避免 IDEA 控制台按行宽截断长文本
            return time + "|" + host + "|" + operationItem + "|" + processInfo + "|" + operation + "|" + createTime;
        }

        /**
         * 演示。
         */
        public static void main(String[] args) {
            List<String> logs = new ArrayList<String>();
            logs.add("<37>Nov 19 13:51:51 BTCSLNMIPL0001 auditd[936581]: CRED_REFR pid=936581 "
                + "uid=0 auid=4294967295 ses=4294967295 msg='op=PAM:setcred "
                + "grantors=pam_kysec,pam_env,pam_unix acct=\"root\" exe=\"/usr/bin/sudo\" "
                + "hostname=? addr=? terminal=? res=success'");
            logs.add("<37>Nov 19 13:51:51 BTCSLNMIPL0002 auditd[936581: CRED_REFR pid=936581 "
                + "uid=0 auid=4294967295 ses=4294967295 msg='op=PAM:setcred "
                + "grantors=pam_kysec,pam_env,pam_unix acct=\"root\" exe=\"/usr/bin/sudo\" "
                + "hostname=? addr=? terminal=? res=success'");
            logs.add("<37>Nov 19 13:51:51 BTCSLNMIPL0003 auditd: CRED_REFR pid=936581 "
                + "uid=0 auid=4294967295 ses=4294967295 msg='op=PAM:setcred "
                + "grantors=pam_kysec,pam_env,pam_unix acct=\"root\" exe=\"/usr/bin/sudo\" "
                + "hostname=? addr=? terminal=? res=success'");
            logs.add("<37>Nov 19 13:51:51 BTCSLNMIPL0004 auditd[]: CRED_REFR pid=936581 "
                + "uid=0 auid=4294967295 ses=4294967295 msg='op=PAM:setcred "
                + "grantors=pam_kysec,pam_env,pam_unix acct=\"root\" exe=\"/usr/bin/sudo\" "
                + "hostname=? addr=? terminal=? res=success'");
            logs.add("<30>Nov 19 13:51:52 polkit-amd-dcs-01-worker-0142 kubelet: "
                + "I1119 13:51:52.116120    8587 prober.go:126] Liveness probe for "
                + "\"nginx-ingress-controller-545cd45c45-gnh_kube-system"
                + "(2f7bf39-aa7-49e6-991c-81f58fe536c):nginx-ingress-controller\" succeeded\"");
            logs.add("<38>Nov 16 23:59:59 ASCTIME14 sshd[653334]: Accepted password for admin "
                + "from 182.251.199.34 port 39114 ssh2");

            int i = 1;
            for (LogEntry entry : parseLines(logs)) {
                log.info("===== 第 " + (i++) + " 组 =====");
                log.info("====={}=====", entry);
            }
        }
    }
}
