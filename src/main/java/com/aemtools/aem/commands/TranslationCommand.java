package com.aemtools.aem.commands;

import com.aemtools.aem.CliFlags;
import com.aemtools.aem.api.TranslationApi;
import com.aemtools.aem.client.AemApiClient;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.util.concurrent.Callable;

/**
 * Command for AEM translation operations.
 * Supports listing translation projects and jobs, and submitting content for translation.
 */
@Command(name = "translation", mixinStandardHelpOptions = true, description = "Check Sites translation readiness",
    subcommands = {
    TranslationCommand.ProjectsCommand.class,
    TranslationCommand.JobsCommand.class,
    TranslationCommand.SubmitCommand.class
})
public class TranslationCommand implements Callable<Integer> {
    @Spec
    private CommandLine.Model.CommandSpec spec;

    @Command(name = "readiness", mixinStandardHelpOptions = true, description = "Compare Sites language-copy trees")
    public int readiness(@Option(names = "--source", required = true) String source,
        @Option(names = "--target", required = true) String target) {
        if (CliFlags.dryRunMode || CliFlags.mockMode) {
            spec.commandLine().getOut().println("Would compare " + source + " with " + target);
            return 0;
        }
        try (AemApiClient client = new AemApiClient()) {
            TranslationApi.Readiness result = new TranslationApi(client).readiness(source, target);
            spec.commandLine().getOut().println(client.getObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValueAsString(result));
            return result.ready() ? 0 : 1;
        } catch (Exception e) {
            spec.commandLine().getErr().println("Translation readiness failed: " + e.getMessage());
            return 1;
        }
    }

    /**
     * Shows usage information when called without subcommand.
     *
     * @return exit code 0
     */
    @Override
    public Integer call() throws Exception {
        spec.commandLine().usage(spec.commandLine().getOut());
        return 0;
    }

    /**
     * Lists translation projects.
     */
    @Command(name = "projects", hidden = true, description = "List translation projects")
    public static class ProjectsCommand implements Callable<Integer> {
        @Option(names = {"-p", "--path"}, description = "Projects path", defaultValue = "/content/projects")
        private String path;

        /**
         * Executes the list translation projects command.
         *
         * @return exit code 0
         * @throws Exception if listing fails
         */
        @Override
        public Integer call() throws Exception {
            System.err.println("translation is not supported yet. Use Sites > Projects > Translation in the AEM UI.");
            return 1;
        }
    }

    /**
     * Lists translation jobs.
     */
    @Command(name = "jobs", hidden = true, description = "List translation jobs")
    public static class JobsCommand implements Callable<Integer> {
        @Option(names = {"-p", "--project"}, description = "Project name")
        private String project;

        /**
         * Executes the list translation jobs command.
         *
         * @return exit code 0
         * @throws Exception if listing fails
         */
        @Override
        public Integer call() throws Exception {
            System.err.println("translation is not supported yet. Use Sites > Projects > Translation in the AEM UI.");
            return 1;
        }
    }

    /**
     * Submits content for translation.
     */
    @Command(name = "submit", hidden = true, description = "Submit content for translation")
    public static class SubmitCommand implements Callable<Integer> {
        @Option(names = {"-p", "--path"}, description = "Content path to translate", required = true)
        private String path;

        @Option(names = {"-l", "--languages"}, description = "Target languages (comma-separated)", required = true)
        private String languages;

        @Option(names = {"-t", "--title"}, description = "Project title")
        private String title;

        /**
         * Executes the submit for translation command.
         *
         * @return exit code 0
         * @throws Exception if submission fails
         */
        @Override
        public Integer call() throws Exception {
            System.err.println("translation is not supported yet. Use Sites > Projects > Translation in the AEM UI.");
            return 1;
        }
    }
}
