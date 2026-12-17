package org.example.revolverui.web;

import org.example.revolverui.dto.EmployeeLoadResponse;
import org.example.revolverui.service.LoadMonitorService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class LoadMonitorController {

    private final LoadMonitorService service;

    public LoadMonitorController(LoadMonitorService service) {
        this.service = service;
    }

    @GetMapping("/api/load-monitor/current")
    public List<EmployeeLoadResponse> getCurrentLoad() {
        return service.getCurrentLoad();
    }
}
