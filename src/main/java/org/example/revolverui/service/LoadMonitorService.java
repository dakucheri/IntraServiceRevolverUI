package org.example.revolverui.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.revolverui.config.AppConfigService;
import org.example.revolverui.dto.EmployeeLoadResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

@Service
public class LoadMonitorService {

    private final AppConfigService config;
    private final String baseUrl;
    private final String auth;
    private static final String TASK_LINK_PREFIX = "https://support2.ffoms.gov.ru/Task/View/";
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();

    public LoadMonitorService(AppConfigService config,
                              @Value("${app.base-url}") String baseUrl,
                              @Value("${app.auth}") String auth) {
        this.config = config;
        this.baseUrl = baseUrl;
        this.auth = auth;
    }

    public List<EmployeeLoadResponse> getCurrentLoad() {
        // активные сотрудники Л2: executorId -> имя
        Map<String, String> execToName = new HashMap<>();
        config.getLine2Employees().forEach(e -> {
            if (e.isEnabled()) execToName.put(e.getExecutorId(), e.name);
        });

        List<JsonNode> tasks = fetchTasks();

        // группируем по ExecutorIds
        Map<String, List<JsonNode>> byExec = new LinkedHashMap<>();
        for (JsonNode t : tasks) {
            JsonNode execs = t.path("ExecutorIds");
            if (!execs.isArray()) continue;
            for (JsonNode e : execs) {
                String id = e.asText();
                if (execToName.containsKey(id)) {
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
        d.setLink(buildLink(id));
        d.setStatus(t.path("StatusId").asText());
        d.setPriority(t.path("PriorityId").asText());
        String svcId = t.path("ServiceId").asText();
        d.setService(serviceMap.getOrDefault(svcId, svcId));
        d.setCreatedAt(t.path("Created").asText(""));
        d.setUpdatedAt(t.path("Changed").asText(""));
        d.setCustomFieldXx(t.path("Field1025").asText(""));
        d.setCustomFieldXy(t.path("Field1029").asText(""));
        return d;
    }

    private String buildLink(String taskId) {
        return TASK_LINK_PREFIX + taskId;
    }

    private final org.slf4j.Logger logger =
            org.slf4j.LoggerFactory.getLogger(LoadMonitorService.class);

    private List<JsonNode> fetchTasks() {
        try {
            String url = baseUrl + "?StatusIds=38,39&fields=Id,StatusId,ServiceId,PriorityId,Created,Changed,Type,ExecutorIds,Field1025,Field1029&PageSize=100";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("Authorization", auth)
                    .GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            logger.info("LoadMonitor: HTTP {} от API", resp.statusCode());
            if (resp.statusCode() / 100 != 2) {
                logger.error("LoadMonitor: тело ответа: {}", resp.body());
                throw new IllegalStateException("API вернул HTTP " + resp.statusCode());
            }
            JsonNode root = mapper.readTree(resp.body());
            JsonNode arr = root.isArray() ? root : root.path("Items");
            List<JsonNode> out = new ArrayList<>();
            if (arr.isArray()) arr.forEach(out::add);
            logger.info("LoadMonitor: получено заявок: {} (корень — {}, первая запись: {})",
                    out.size(),
                    root.isArray() ? "массив" : root.fieldNames().hasNext() ? root.fieldNames().next() : "пустой объект",
                    out.isEmpty() ? "-" : out.get(0).toString().substring(0, Math.min(300, out.get(0).toString().length())));
            return out;
        } catch (Exception e) {
            logger.error("LoadMonitor: ошибка получения заявок", e);
            return List.of();
        }
    }

}
