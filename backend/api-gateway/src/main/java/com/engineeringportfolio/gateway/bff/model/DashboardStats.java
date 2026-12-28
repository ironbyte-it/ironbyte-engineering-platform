package com.engineeringportfolio.gateway.bff.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Statistiques agrégées du tableau de bord admin (contrat REST analytics-service). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DashboardStats(
        int totalProjects,
        int totalPosts,
        int totalMessages,
        int unreadMessages,
        int totalComments,
        int totalVisits,
        String generatedAt
) {
}
