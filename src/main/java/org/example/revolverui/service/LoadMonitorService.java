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

    private static final Map<String, String> STATUS_MAP = Map.of(
            "38", "В работе Л2",
            "39", "В работе Л3"
    );

    private static final Map<String, String> PRIORITY_MAP = Map.of(
            "9", "Средний",
            "10", "Высокий",
            "11", "Низкий",
            "13", "Критичный"
    );

    private static final Map<String, String> SERVICE_MAP = Map.ofEntries(
            Map.entry("17", "ФПУМП"),
            Map.entry("19", "ФЕРЗЛ"),
            Map.entry("20", "УС"),
            Map.entry("21", "ЦМП"),
            Map.entry("22", "СИСЗЛ"),
            Map.entry("46", "ЦМП (Сопровождение 2026)"),
            Map.entry("47", "ФЕРЗЛ (Сопровождение 2026)"),
            Map.entry("48", "ФПУМП (сопровождение 2026)"),
            Map.entry("49", "УС (Сопровождение 2026)"),
            Map.entry("50", "СИСЗЛ (Сопровождение 2026)"),
            Map.entry("61", "СИСЗЛ (Внедрение 2026)"),
            Map.entry("62", "ЦМП (Внедрение 2026)"),
            Map.entry("63", "УС (Внедрение 2026)"),
            Map.entry("64", "ФПУМП (Внедрение 2026)"),
            Map.entry("65", "ФЕРЗЛ (Внедрение 2026)")
    );

    /** Субъекты для типа заявки 5 (поле 1029). */
    private static final Map<String, String> SUBJECT_TYPE5 = Map.ofEntries(
            Map.entry("210", "01 - Республика Адыгея (Адыгея)"),
            Map.entry("211", "02 - Республика Башкортостан"),
            Map.entry("212", "03 - Республика Бурятия"),
            Map.entry("213", "04 - Республика Алтай"),
            Map.entry("214", "05 - Республика Дагестан"),
            Map.entry("215", "06 - Республика Ингушетия"),
            Map.entry("216", "07 - Кабардино-Балкарская Республика"),
            Map.entry("217", "08 - Республика Калмыкия"),
            Map.entry("218", "09 - Карачаево-Черкесская Республика"),
            Map.entry("219", "10 - Республика Карелия"),
            Map.entry("220", "11 - Республика Коми"),
            Map.entry("221", "12 - Республика Марий Эл"),
            Map.entry("222", "13 - Республика Мордовия"),
            Map.entry("223", "14 - Республика Саха (Якутия)"),
            Map.entry("224", "15 - Республика Северная Осетия - Алания"),
            Map.entry("225", "16 - Республика Татарстан (Татарстан)"),
            Map.entry("226", "17 - Республика Тыва"),
            Map.entry("227", "18 - Удмуртская Республика"),
            Map.entry("228", "19 - Республика Хакасия"),
            Map.entry("229", "20 - Чеченская Республика"),
            Map.entry("230", "21 - Чувашская Республика - Чувашия"),
            Map.entry("231", "22 - Алтайский край"),
            Map.entry("232", "23 - Краснодарский край"),
            Map.entry("233", "24 - Красноярский край"),
            Map.entry("234", "25 - Приморский край"),
            Map.entry("235", "26 - Ставропольский край"),
            Map.entry("236", "27 - Хабаровский край"),
            Map.entry("237", "28 - Амурская область"),
            Map.entry("238", "29 - Архангельская область"),
            Map.entry("239", "30 - Астраханская область"),
            Map.entry("240", "31 - Белгородская область"),
            Map.entry("241", "32 - Брянская область"),
            Map.entry("242", "33 - Владимирская область"),
            Map.entry("243", "34 - Волгоградская область"),
            Map.entry("244", "35 - Вологодская область"),
            Map.entry("245", "36 - Воронежская область"),
            Map.entry("246", "37 - Ивановская область"),
            Map.entry("247", "38 - Иркутская область"),
            Map.entry("248", "39 - Калининградская область"),
            Map.entry("249", "40 - Калужская область"),
            Map.entry("250", "41 - Камчатский край"),
            Map.entry("251", "42 - Кемеровская область"),
            Map.entry("252", "43 - Кировская область"),
            Map.entry("253", "44 - Костромская область"),
            Map.entry("254", "45 - Курганская область"),
            Map.entry("255", "46 - Курская область"),
            Map.entry("256", "47 - Ленинградская область"),
            Map.entry("257", "48 - Липецкая область"),
            Map.entry("258", "49 - Магаданская область"),
            Map.entry("259", "50 - Московская область"),
            Map.entry("260", "51 - Мурманская область"),
            Map.entry("261", "52 - Нижегородская область"),
            Map.entry("262", "53 - Новгородская область"),
            Map.entry("263", "54 - Новосибирская область"),
            Map.entry("264", "55 - Омская область"),
            Map.entry("265", "56 - Оренбургская область"),
            Map.entry("266", "57 - Орловская область"),
            Map.entry("267", "58 - Пензенская область"),
            Map.entry("268", "59 - Пермский край"),
            Map.entry("269", "60 - Псковская область"),
            Map.entry("270", "61 - Ростовская область"),
            Map.entry("271", "62 - Рязанская область"),
            Map.entry("272", "63 - Самарская область"),
            Map.entry("273", "64 - Саратовская область"),
            Map.entry("274", "65 - Сахалинская область"),
            Map.entry("275", "66 - Свердловская область"),
            Map.entry("276", "67 - Смоленская область"),
            Map.entry("277", "68 - Тамбовская область"),
            Map.entry("278", "69 - Тверская область"),
            Map.entry("279", "70 - Томская область"),
            Map.entry("280", "71 - Тульская область"),
            Map.entry("281", "72 - Тюменская область"),
            Map.entry("282", "73 - Ульяновская область"),
            Map.entry("283", "74 - Челябинская область"),
            Map.entry("284", "75 - Забайкальский край"),
            Map.entry("285", "76 - Ярославская область"),
            Map.entry("286", "77 - г. Москва"),
            Map.entry("287", "78 - г. Санкт-Петербург"),
            Map.entry("288", "79 - Еврейская автономная область"),
            Map.entry("289", "83 - Ненецкий автономный округ"),
            Map.entry("290", "86 - Ханты-Мансийский автономный округ - Югра"),
            Map.entry("291", "87 - Чукотский автономный округ"),
            Map.entry("292", "89 - Ямало-Ненецкий автономный округ"),
            Map.entry("579", "90 - Запорожская область"),
            Map.entry("293", "91 - Республика Крым"),
            Map.entry("294", "92 - г. Севастополь"),
            Map.entry("580", "93 - Донецкая Народная Республика"),
            Map.entry("581", "94 - Луганская Народная Республика"),
            Map.entry("582", "95 - Херсонская область"),
            Map.entry("295", "99 - Иные территории, включая город и космодром Байконур")
    );

    /** Субъекты для типа заявки 3 (поле 1027). */
    private static final Map<String, String> SUBJECT_TYPE3 = Map.ofEntries(
            Map.entry("38", "01 - Республика Адыгея (Адыгея)"),
            Map.entry("39", "02 - Республика Башкортостан"),
            Map.entry("40", "03 - Республика Бурятия"),
            Map.entry("41", "04 - Республика Алтай"),
            Map.entry("42", "05 - Республика Дагестан"),
            Map.entry("43", "06 - Республика Ингушетия"),
            Map.entry("44", "07 - Кабардино-Балкарская Республика"),
            Map.entry("45", "08 - Республика Калмыкия"),
            Map.entry("46", "09 - Карачаево-Черкесская Республика"),
            Map.entry("47", "10 - Республика Карелия"),
            Map.entry("48", "11 - Республика Коми"),
            Map.entry("49", "12 - Республика Марий Эл"),
            Map.entry("50", "13 - Республика Мордовия"),
            Map.entry("51", "14 - Республика Саха (Якутия)"),
            Map.entry("52", "15 - Республика Северная Осетия - Алания"),
            Map.entry("53", "16 - Республика Татарстан (Татарстан)"),
            Map.entry("54", "17 - Республика Тыва"),
            Map.entry("55", "18 - Удмуртская Республика"),
            Map.entry("56", "19 - Республика Хакасия"),
            Map.entry("57", "20 - Чеченская Республика"),
            Map.entry("58", "21 - Чувашская Республика - Чувашия"),
            Map.entry("59", "22 - Алтайский край"),
            Map.entry("60", "23 - Краснодарский край"),
            Map.entry("61", "24 - Красноярский край"),
            Map.entry("62", "25 - Приморский край"),
            Map.entry("63", "26 - Ставропольский край"),
            Map.entry("64", "27 - Хабаровский край"),
            Map.entry("65", "28 - Амурская область"),
            Map.entry("66", "29 - Архангельская область"),
            Map.entry("67", "30 - Астраханская область"),
            Map.entry("68", "31 - Белгородская область"),
            Map.entry("69", "32 - Брянская область"),
            Map.entry("70", "33 - Владимирская область"),
            Map.entry("71", "34 - Волгоградская область"),
            Map.entry("72", "35 - Вологодская область"),
            Map.entry("73", "36 - Воронежская область"),
            Map.entry("74", "37 - Ивановская область"),
            Map.entry("75", "38 - Иркутская область"),
            Map.entry("76", "39 - Калининградская область"),
            Map.entry("77", "40 - Калужская область"),
            Map.entry("78", "41 - Камчатский край"),
            Map.entry("79", "42 - Кемеровская область"),
            Map.entry("80", "43 - Кировская область"),
            Map.entry("81", "44 - Костромская область"),
            Map.entry("82", "45 - Курганская область"),
            Map.entry("83", "46 - Курская область"),
            Map.entry("84", "47 - Ленинградская область"),
            Map.entry("85", "48 - Липецкая область"),
            Map.entry("86", "49 - Магаданская область"),
            Map.entry("87", "50 - Московская область"),
            Map.entry("88", "51 - Мурманская область"),
            Map.entry("89", "52 - Нижегородская область"),
            Map.entry("90", "53 - Новгородская область"),
            Map.entry("91", "54 - Новосибирская область"),
            Map.entry("92", "55 - Омская область"),
            Map.entry("93", "56 - Оренбургская область"),
            Map.entry("94", "57 - Орловская область"),
            Map.entry("95", "58 - Пензенская область"),
            Map.entry("96", "59 - Пермский край"),
            Map.entry("97", "60 - Псковская область"),
            Map.entry("98", "61 - Ростовская область"),
            Map.entry("99", "62 - Рязанская область"),
            Map.entry("100", "63 - Самарская область"),
            Map.entry("101", "64 - Саратовская область"),
            Map.entry("102", "65 - Сахалинская область"),
            Map.entry("103", "66 - Свердловская область"),
            Map.entry("104", "67 - Смоленская область"),
            Map.entry("105", "68 - Тамбовская область"),
            Map.entry("106", "69 - Тверская область"),
            Map.entry("107", "70 - Томская область"),
            Map.entry("108", "71 - Тульская область"),
            Map.entry("109", "72 - Тюменская область"),
            Map.entry("110", "73 - Ульяновская область"),
            Map.entry("111", "74 - Челябинская область"),
            Map.entry("112", "75 - Забайкальский край"),
            Map.entry("113", "76 - Ярославская область"),
            Map.entry("114", "77 - г. Москва"),
            Map.entry("115", "78 - г. Санкт-Петербург"),
            Map.entry("116", "79 - Еврейская автономная область"),
            Map.entry("117", "83 - Ненецкий автономный округ"),
            Map.entry("118", "86 - Ханты-Мансийский автономный округ - Югра"),
            Map.entry("119", "87 - Чукотский автономный округ"),
            Map.entry("120", "89 - Ямало-Ненецкий автономный округ"),
            Map.entry("578", "90 - Запорожская область"),
            Map.entry("121", "91 - Республика Крым"),
            Map.entry("122", "92 - г. Севастополь"),
            Map.entry("575", "93 - Донецкая Народная Республика"),
            Map.entry("576", "94 - Луганская Народная Республика"),
            Map.entry("577", "95 - Херсонская область"),
            Map.entry("123", "99 - Иные территории, включая город и космодром Байконур")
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

        List<EmployeeLoadResponse> result = new ArrayList<>();
        for (String execId : execToName.keySet()) {
            List<JsonNode> list = byExec.getOrDefault(execId, Collections.emptyList());
            EmployeeLoadResponse r = new EmployeeLoadResponse();
            r.setEmployeeName(execToName.get(execId));
            r.setActiveCount(list.size());
            List<EmployeeLoadResponse.TaskDetail> details = new ArrayList<>();
            for (JsonNode t : list) details.add(toDetail(t));
            r.setTasks(details);
            result.add(r);
        }
        result.sort(Comparator.comparingInt(EmployeeLoadResponse::getActiveCount).reversed());
        return result;
    }

    private EmployeeLoadResponse.TaskDetail toDetail(JsonNode t) {
        EmployeeLoadResponse.TaskDetail d = new EmployeeLoadResponse.TaskDetail();
        String id = t.path("Id").asText();
        d.setLink(TASK_LINK_PREFIX + id);

        String status = t.path("StatusId").asText("");
        d.setStatus(STATUS_MAP.getOrDefault(status, status));

        String priority = t.path("PriorityId").asText("");
        d.setPriority(PRIORITY_MAP.getOrDefault(priority, priority));

        String svc = t.path("ServiceId").asText("");
        Map<String, String> cfgService = config.getServiceMap();
        d.setService(SERVICE_MAP.containsKey(svc) ? SERVICE_MAP.get(svc)
                : cfgService.getOrDefault(svc, svc));

        d.setType(t.path("Type").asText(""));
        d.setDeadline(fmtDate(t.path("Deadline").asText("")));
        d.setCreatedAt(fmtDate(t.path("Created").asText("")));
        d.setUpdatedAt(fmtDate(t.path("Changed").asText("")));

        String typeId = t.path("TypeId").asText("");
        String data = t.path("Data").asText("");

        // Тип 5 -> субъект в 1029, Jira в 1025; тип 3 -> субъект в 1027, Jira в 1023
        String subjectId = "";
        String jira = "";
        if ("5".equals(typeId)) {
            subjectId = extractField(data, "1029");
            jira = extractField(data, "1025");
        } else if ("3".equals(typeId)) {
            subjectId = extractField(data, "1027");
            jira = extractField(data, "1023");
        } else {
            logger.info("LoadMonitor: заявка {}: тип {} без известных полей субъекта/Jira", id, typeId);
        }

        if (!subjectId.isEmpty()) {
            boolean known = SUBJECT_TYPE5.containsKey(subjectId) || SUBJECT_TYPE3.containsKey(subjectId);
            if (!known) {
                logger.info("LoadMonitor: заявка {}: субъект ID {} (тип {}) нет в словаре", id, subjectId, typeId);
            }
        }
        Map<String, String> subjDict = "5".equals(typeId) ? SUBJECT_TYPE5
                : "3".equals(typeId) ? SUBJECT_TYPE3 : Collections.emptyMap();
        d.setCustomFieldXy(subjDict.getOrDefault(subjectId, subjectId));
        d.setCustomFieldXx(jira);
        return d;
    }

    private static String extractField(String data, String fieldId) {
        if (data == null || data.isEmpty()) return "";
        Matcher m = Pattern.compile("<field id=\"" + fieldId + "\">([^<]*)</field>").matcher(data);
        return m.find() ? m.group(1).trim() : "";
    }

    /** "2026-12-17T18:02:58.508179" -> "17.12.2026 18:02"; не распарсилось — вернёт как есть. */
    private static String fmtDate(String iso) {
        if (iso == null || iso.isEmpty()) return "";
        try {
            return java.time.LocalDateTime.parse(iso.substring(0, Math.min(19, iso.length())))
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
        } catch (Exception e) {
            return iso;
        }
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
