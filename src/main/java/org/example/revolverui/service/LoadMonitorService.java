package org.example.revolverui.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.conn.ssl.NoopHostnameVerifier;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.ssl.SSLContexts;
import org.apache.http.util.EntityUtils;
import org.example.revolverui.config.AppConfigService;
import org.example.revolverui.dto.EmployeeLoadResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.net.ssl.SSLContext;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class LoadMonitorService {

    private static final Logger logger = LoggerFactory.getLogger(LoadMonitorService.class);
    private static final String TASK_LINK_PREFIX = "https://support2.ffoms.gov.ru/Task/View/";

    /** Статусы заявок. */
    private static final Map<String, String> STATUS_MAP = Map.of(
            "38", "В работе Л2",
            "39", "В работе Л3"
    );

    /** Приоритеты. */
    private static final Map<String, String> PRIORITY_MAP = Map.of(
            "9", "Средний",
            "10", "Высокий",
            "11", "Низкий",
            "13", "Критичный"
    );

    /** Словарь субъектов для заявок с полем 1029. */
    private static final Map<String, String> SUBJECT_DICT_1029 = Map.ofEntries(
            Map.entry("79", "42 - Кемеровская область")
    );

    /** Словарь субъектов для заявок с полем 1027. */
    private static final Map<String, String> SUBJECT_DICT_1027 = Map.ofEntries(
            Map.entry("221", "12 - Республика Мордовия"),
            Map.entry("251", "42 - Кемеровская область"),
            Map.entry("49", "49 - Магаданская область")
    );

    /** Поле -> словарь субъектов (у разных типов заявок своё поле и свой словарь). */
    private static final Map<String, Map<String, String>> SUBJECT_DICTS = Map.of(
            "1029", SUBJECT_DICT_1029,
            "1027", SUBJECT_DICT_1027
    );

    private final AppConfigService config;
    private final String baseUrl;
    private final String auth;
    private final ObjectMapper mapper = new ObjectMapper();

    public LoadMonitorService(AppConfigService config,
                              @Value("${app.base-url}") String baseUrl,
                              @Value("${app.auth}") String auth) {
        this.config = config;
        this.baseUrl = baseUrl;
        this.auth = auth;
        logger.info("!!! LOAD MONITOR SERVICE INITIALIZED !!!");
    }

    public List<EmployeeLoadResponse> getCurrentLoad() {
        Map<String, String> execToName = new HashMap<>();
        config.getLine2Employees().forEach(e -> {
            if (e.isEnabled()) execToName.put(e.getExecutorId(), e.name);
        });

        List<JsonNode> tasks = fetchTasks();

        Map<String, List<JsonNode>> byExec = new LinkedHashMap<>();
        for (JsonNode t : tasks) {
            String execs = t.path("ExecutorIds").asText("");
            for (String id : execs.split(",")) {
                id = id.trim();
                if (!id.isEmpty() && execToName.containsKey(id)) {
                    byExec.computeIfAbsent(id, k -> new ArrayList<>()).add(t);
                }
            }
        }

        Map<String, String> serviceMap = config.getServiceMap();

        List<EmployeeLoadResponse> result = new ArrayList<>();
        for (String execId : execToName.keySet()) {
            List<JsonNode> list = byExec.getOrDefault(execId, Collections.emptyList());
            EmployeeLoadResponse r = new EmployeeLoadResponse();
            r.setEmployeeName(execToName.get(execId));
            r.setActiveCount(list.size());
            List<EmployeeLoadResponse.TaskDetail> details = new ArrayList<>();
            for (JsonNode t : list) details.add(toDetail(t, serviceMap));
            r.setTasks(details);
            result.add(r);
        }
        result.sort(Comparator.comparingInt(EmployeeLoadResponse::getActiveCount).reversed());
        return result;
    }

    private EmployeeLoadResponse.TaskDetail toDetail(JsonNode t, Map<String, String> serviceMap) {
        EmployeeLoadResponse.TaskDetail d = new EmployeeLoadResponse.TaskDetail();
        String id = t.path("Id").asText();
        d.setLink(TASK_LINK_PREFIX + id);

        String status = t.path("StatusId").asText("");
        d.setStatus(STATUS_MAP.getOrDefault(status, status));

        String priority = t.path("PriorityId").asText("");
        d.setPriority(PRIORITY_MAP.getOrDefault(priority, priority));

        String svcId = t.path("ServiceId").asText();
        d.setService(serviceMap.getOrDefault(svcId, svcId));
        d.setCreatedAt(t.path("Created").asText(""));
        d.setUpdatedAt(t.path("Changed").asText(""));

        String data = t.path("Data").asText("");

        // Субъект: поле 1029 или 1027 — берём то, которое встречается в Data последним
        // (после смены типа заявки старое значение остаётся, актуально последнее правленное)
        String[] subj = extractLastField(data, "1029", "1027");
        Map<String, String> dict = SUBJECT_DICTS.get(subj[1]);
        if (dict != null && !subj[0].isEmpty() && !dict.containsKey(subj[0])) {
            logger.info("LoadMonitor: заявка {}: субъект ID {} (поле {}) нет в словаре", id, subj[0], subj[1]);
        }
        d.setCustomFieldXy(dict != null ? dict.getOrDefault(subj[0], subj[0]) : subj[0]);

        // Задача в Jira: поле 1025 или 1023 — аналогично, последнее правленное
        String[] jira = extractLastField(data, "1025", "1023");
        d.setCustomFieldXx(jira[0]);

        return d;
    }

    /**
     * Ищет среди перечисленных полей последнее непустое значение.
     * Возвращает массив: [0] — значение, [1] — id поля, из которого оно взято.
     * Если ни одно поле не заполнено — возвращает ["", ""].
     */
    private static String[] extractLastField(String data, String... fieldIds) {
        String bestValue = "";
        String bestId = "";
        int bestPos = -1;
        if (data == null || data.isEmpty()) return new String[]{"", ""};
        for (String fid : fieldIds) {
            Matcher m = Pattern.compile("<field id=\"" + fid + "\">([^<]*)</field>").matcher(data);
            while (m.find()) {
                String val = m.group(1).trim();
                if (!val.isEmpty() && m.start() >= bestPos) {
                    bestPos = m.start();
                    bestValue = val;
                    bestId = fid;
                }
            }
        }
        return new String[]{bestValue, bestId};
    }

    private List<JsonNode> fetchTasks() {
        List<JsonNode> out = new ArrayList<>();
        int page = 1;
        final int pageSize = 100;

        while (page <= 50) { // предохранитель: максимум 5000 заявок
            String url = baseUrl + "?StatusIds=38,39&PageSize=" + pageSize + "&Page=" + page;
            try (CloseableHttpClient client = createClient()) {
                HttpGet get = new HttpGet(url);
                get.setHeader("Authorization", auth);
                try (CloseableHttpResponse resp = client.execute(get)) {
                    int status = resp.getStatusLine().getStatusCode();
                    if (status / 100 != 2) {
                        logger.error("LoadMonitor: HTTP {} на странице {}, тело: {}", status, page,
                                EntityUtils.toString(resp.getEntity(), StandardCharsets.UTF_8));
                        break; // отдаём то, что успели собрать
                    }
                    JsonNode root = mapper.readTree(
                            EntityUtils.toString(resp.getEntity(), StandardCharsets.UTF_8));
                    JsonNode arr = root.path("Tasks");
                    int added = 0;
                    if (arr.isArray()) {
                        for (JsonNode t : arr) {
                            out.add(t);
                            added++;
                        }
                    }
                    logger.info("LoadMonitor: страница {}: получено {}, всего собрано {}",
                            page, added, out.size());
                    if (added < pageSize) break; // последняя страница
                }
            } catch (Exception e) {
                logger.error("LoadMonitor: ошибка получения заявок на странице {}: {}: {}",
                        page, e.getClass().getName(), e.getMessage(), e);
                break;
            }
            page++;
        }
        return out;
    }

    /** Клиент с доверием к любому сертификату — для внутреннего портала с самоподписанным сертификатом. */
    private CloseableHttpClient createClient() throws Exception {
        SSLContext sslContext = SSLContexts.custom()
                .loadTrustMaterial(null, (chain, authType) -> true)
                .build();
        SSLConnectionSocketFactory socketFactory =
                new SSLConnectionSocketFactory(sslContext, NoopHostnameVerifier.INSTANCE);
        return HttpClients.custom()
                .setSSLSocketFactory(socketFactory)
                .build();
    }
}
