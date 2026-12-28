package com.engineeringportfolio.gateway.bff.model;

import java.util.List;
import java.util.Objects;

/** Agrégat de la page d'accueil, composé en parallèle depuis plusieurs services. */
public record HomePage(
        Profile profile,
        List<Skill> skills,
        List<Project> featuredProjects,
        List<BlogPost> latestPosts
) {
    public HomePage {
        skills = skills == null ? List.of() : skills.stream().filter(Objects::nonNull).toList();
        featuredProjects = featuredProjects == null
                ? List.of()
                : featuredProjects.stream().filter(Objects::nonNull).toList();
        latestPosts = latestPosts == null
                ? List.of()
                : latestPosts.stream().filter(Objects::nonNull).toList();
    }
}
