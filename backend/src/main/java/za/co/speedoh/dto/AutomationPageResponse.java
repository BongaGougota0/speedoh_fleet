package za.co.speedoh.dto;

import java.util.List;

public record AutomationPageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean last) {
}
