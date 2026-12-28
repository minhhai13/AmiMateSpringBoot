package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.NotNull;

public record ReportMessageRequest(@NotNull Reason reason) {
    public enum Reason {
        HATE("Xúc phạm, thù ghét"),
        SEXUAL("Tình dục, nhạy cảm"),
        DANGEROUS("Bạo lực, nguy hiểm"),
        MISLEADING("Sai sự thật, gây hiểu lầm"),
        OTHER("Lý do khác");

        private final String label;

        Reason(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }
}
