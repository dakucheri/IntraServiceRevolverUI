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

    /** Субъект (выпадающий список): id 1029 или 1027 — зависит от типа заявки. */
    private static final Pattern FIELD_SUBJECT_A = Pattern.compile("<field id=\"1029\">([^<]*)</field>");
    private static final Pattern FIELD_SUBJECT_B = Pattern.compile("<field id=\"1027\">([^<]*)</field>");

    /** Задача в Jira: id 1025 или 1023 — аналогично, зависит от типа заявки. */
    private static final Pattern FIELD_JIRA_A = Pattern.compile("<field id=\"1025\">([^<]*)</field>");
    private static final Pattern FIELD_JIRA_B = Pattern.compile("<field id=\"1023\">([^<]*)</field>");

    /**
     * Словарь ID -> название региона (выпадающий список).
     * Пока заполнен только проверенными значениями; дополняется из формы заявки в веб-интерфейсе.
     */
    private static final Map<String, String> REGION_DICT = Map.ofEntries(
            Map.entry("221", "Республика Мордовия"),
            Map.entry("251", "Кемеровская область — Кузбасс"),
            Map.entry("79", "Кемеровская область — Кузбасс")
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
        d.setStatus(t.path("StatusId").asText());
        d.setPriority(t.path("PriorityId").asText());
        String svcId = t.path("ServiceId").asText();
        d.setService(serviceMap.getOrDefault(svcId, svcId));
        d.setCreatedAt(t.path("Created").asText(""));
        d.setUpdatedAt(t.path("Changed").asText(""));

        String data = t.path("Data").asText("");

        // Субъект: 1029 или 1027, берём первое заполненное; ID переводим в название региона
        String subject = extractField(data, FIELD_SUBJECT_A);
        if (subject.isEmpty()) subject = extractField(data, FIELD_SUBJECT_B);
        d.setCustomFieldXy(REGION_DICT.getOrDefault(subject, subject));

        // Задача в Jira: 1025 или 1023, берём первое заполненное
        String jira = extractField(data, FIELD_JIRA_A);
        if (jira.isEmpty()) jira = extractField(data, FIELD_JIRA_B);
        d.setCustomFieldXx(jira);

        return d;
    }

    private static String extractField(String data, Pattern p) {
        if (data == null || data.isEmpty()) return "";
        Matcher m = p.matcher(data);
        return m.find() ? m.group(1).trim() : "";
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
