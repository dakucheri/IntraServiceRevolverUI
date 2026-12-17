package org.example.revolverui.dto;

import java.util.List;

public class EmployeeLoadResponse {
    private String employeeName;
    private int activeCount;
    private List<TaskDetail> tasks;

    public String getEmployeeName() { return employeeName; }
    public void setEmployeeName(String v) { this.employeeName = v; }
    public int getActiveCount() { return activeCount; }
    public void setActiveCount(int v) { this.activeCount = v; }
    public List<TaskDetail> getTasks() { return tasks; }
    public void setTasks(List<TaskDetail> v) { this.tasks = v; }

    public static class TaskDetail {
        private String link;
        private String status;
        private String priority;
        private String service;
        private String customFieldXx;
        private String customFieldXy;
        private String updatedAt;
        private String createdAt;

        public String getLink() { return link; }
        public void setLink(String v) { this.link = v; }
        public String getStatus() { return status; }
        public void setStatus(String v) { this.status = v; }
        public String getPriority() { return priority; }
        public void setPriority(String v) { this.priority = v; }
        public String getService() { return service; }
        public void setService(String v) { this.service = v; }
        public String getCustomFieldXx() { return customFieldXx; }
        public void setCustomFieldXx(String v) { this.customFieldXx = v; }
        public String getCustomFieldXy() { return customFieldXy; }
        public void setCustomFieldXy(String v) { this.customFieldXy = v; }
        public String getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(String v) { this.updatedAt = v; }
        public String getCreatedAt() { return createdAt; }
        public void setCreatedAt(String v) { this.createdAt = v; }
        private String type;
        private String deadline;

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }

        public String getDeadline() { return deadline; }
        public void setDeadline(String deadline) { this.deadline = deadline; }

    }
}
