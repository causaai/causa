package com.causa.agent.skills;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SkillsToolProviderFactoryTest {

    @TempDir
    Path dir;

    private void skill(String name) throws IOException {
        Path folder = Files.createDirectories(dir.resolve(name));
        Files.writeString(folder.resolve("SKILL.md"),
                "---\nname: " + name + "\ndescription: Skill " + name + "\n---\nBody of " + name + "\n");
    }

    @Test
    void noSkillsMeansNoProvider() {
        SkillsToolProviderFactory factory = new SkillsToolProviderFactory(dir);

        assertThat(factory.create(null)).isEmpty();
        assertThat(factory.create(List.of())).isEmpty();
    }

    @Test
    void buildsAProviderForTheNamedSkills() throws IOException {
        skill("alpha");
        skill("beta");

        assertThat(new SkillsToolProviderFactory(dir).create(List.of("alpha"))).isPresent();
        assertThat(new SkillsToolProviderFactory(dir).create(List.of("alpha", "beta"))).isPresent();
    }

    @Test
    void aMissingSkillFailsAndIsNamed() throws IOException {
        skill("alpha");

        assertThatThrownBy(() -> new SkillsToolProviderFactory(dir).create(List.of("alpha", "ghost")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ghost")
                .hasMessageNotContaining("alpha]");
    }

    @Test
    void shippedSkillLoads() {
        assertThat(new SkillsToolProviderFactory(Path.of("skills")).create(List.of("kubernetes-diagnostics"))).isPresent();
    }
}
