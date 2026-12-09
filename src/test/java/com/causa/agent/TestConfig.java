package com.causa.agent;

import com.causa.agent.config.AgentRuntimeConfig;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Hand-built {@link AgentRuntimeConfig} for unit tests, so no Quarkus boot is needed. */
public final class TestConfig {

    public String name;
    public String definitionsDir = "agents";
    public String provider;
    public String modelName;
    public String baseUrl;
    public String apiKey;
    public int timeoutSeconds = 30;
    public String vertexProject;
    public String vertexLocation = "us-east5";
    public String vertexCredentials;
    public String skillsDir = "skills";
    public final Map<String, AgentRuntimeConfig.McpServer> mcp = new HashMap<>();

    public static TestConfig openAi(String baseUrl) {
        TestConfig c = new TestConfig();
        c.provider = "openai";
        c.modelName = "stub";
        c.apiKey = "dummy";
        c.baseUrl = baseUrl;
        return c;
    }

    public TestConfig mcpServer(String name, String url) {
        mcp.put(name, new AgentRuntimeConfig.McpServer() {
            @Override
            public String url() {
                return url;
            }

            @Override
            public int timeoutSec() {
                return 5;
            }
        });
        return this;
    }

    public AgentRuntimeConfig build() {
        TestConfig c = this;
        return new AgentRuntimeConfig() {
            @Override
            public Optional<String> name() {
                return Optional.ofNullable(c.name);
            }

            @Override
            public String definitionsDir() {
                return c.definitionsDir;
            }

            @Override
            public Llm llm() {
                return new Llm() {
                    @Override
                    public Optional<String> provider() {
                        return Optional.ofNullable(c.provider);
                    }

                    @Override
                    public Optional<String> modelName() {
                        return Optional.ofNullable(c.modelName);
                    }

                    @Override
                    public Optional<String> baseUrl() {
                        return Optional.ofNullable(c.baseUrl);
                    }

                    @Override
                    public Optional<String> apiKey() {
                        return Optional.ofNullable(c.apiKey);
                    }

                    @Override
                    public int timeoutSeconds() {
                        return c.timeoutSeconds;
                    }

                    @Override
                    public Vertex vertex() {
                        return new Vertex() {
                            @Override
                            public Optional<String> projectId() {
                                return Optional.ofNullable(c.vertexProject);
                            }

                            @Override
                            public String location() {
                                return c.vertexLocation;
                            }

                            @Override
                            public Optional<String> credentials() {
                                return Optional.ofNullable(c.vertexCredentials);
                            }
                        };
                    }
                };
            }

            @Override
            public Skills skills() {
                return () -> c.skillsDir;
            }

            @Override
            public Map<String, McpServer> mcp() {
                return c.mcp;
            }
        };
    }
}
