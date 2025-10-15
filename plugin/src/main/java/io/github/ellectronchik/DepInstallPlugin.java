package io.github.ellectronchik;

import io.github.ellectronchik.tasks.InstallDepTask;
import org.gradle.api.Plugin;
import org.gradle.api.Project;

public class DepInstallPlugin implements Plugin<Project> {
    @Override
    public void apply(Project target) {
        target.getTasks().register("installDependency", InstallDepTask.class, task -> {
            task.setGroup("dependencies");
            task.setDescription("Installs a dependency into a module and updates libs.versions.toml");
            task.setAlias("depAdd");
        });
    }
}
