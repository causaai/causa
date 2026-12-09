package com.causa.agent.skills;

import com.causa.agent.config.AgentRuntimeConfig;
import dev.langchain4j.service.tool.ToolProvider;
import dev.langchain4j.skills.FileSystemSkill;
import dev.langchain4j.skills.FileSystemSkillLoader;
import dev.langchain4j.skills.Skills;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds a skills {@link ToolProvider} limited to the skills named in {@code agent.yaml}.
 * <p>
 * Skill files are shipped in the image under {@link AgentRuntimeConfig.Skills#directory()}. The plain
 * {@code langchain4j-skills} library is used instead of {@code quarkus-langchain4j-skills} because the
 * extension has one global {@code directories} setting and cannot scope skills per agent.
 */
@ApplicationScoped
public class SkillsToolProviderFactory {

    private final Path skillsDir;

    @Inject
    public SkillsToolProviderFactory(AgentRuntimeConfig config) {
        this.skillsDir = Path.of(Objects.requireNonNull(config, "config").skills().directory());
    }

    SkillsToolProviderFactory(Path skillsDir) {
        this.skillsDir = skillsDir;
    }

    /**
     * @return a provider exposing only the named skills, or empty if the agent lists none
     * @throws IllegalStateException if a listed skill is not found
     */
    public Optional<ToolProvider> create(List<String> skillNames) {
        if (skillNames == null || skillNames.isEmpty()) {
            return Optional.empty();
        }

        List<FileSystemSkill> available = FileSystemSkillLoader.loadSkills(skillsDir);
        Set<String> wanted = Set.copyOf(skillNames);
        List<FileSystemSkill> selected = available.stream()
                .filter(skill -> wanted.contains(skill.name()))
                .toList();

        if (selected.size() != wanted.size()) {
            Set<String> found = selected.stream().map(FileSystemSkill::name).collect(Collectors.toSet());
            Set<String> missing = wanted.stream().filter(n -> !found.contains(n)).collect(Collectors.toSet());
            throw new IllegalStateException("Skills not found in " + skillsDir + ": " + missing);
        }
        return Optional.of(Skills.from(selected).toolProvider());
    }
}
