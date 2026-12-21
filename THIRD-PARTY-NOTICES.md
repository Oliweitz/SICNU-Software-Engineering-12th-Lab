# 第三方许可证清单（Third-Party Notices）

本文件由 `trivy fs --scanners license` 扫描生成（2026-12-07），用于记录项目直接与传递依赖的许可证信息，便于后续商用或分发时评审。

> **2026-12-21 更新说明**：后端已升级 Spring Boot 4.2.1 / Spring Framework 7 / Jackson 3 / MyBatis-Plus 3.5.19 / springdoc 3.3.0，传递依赖的版本与部分坐标已变化（下方表格为 12-07 快照，尚待联网环境重跑 `trivy fs --scanners license` 刷新）。受限许可证项与上一轮一致：`logback`（LGPL-2.1-only）、`jakarta.annotation-api` / `jakarta.mail`（GPL-2.0-with-classpath-exception）、`jsqlparser`（Apache-2.0 / LGPL-2.1 双许可）、`mysql-connector-j`（GPL-2.0 + Universal FOSS Exception）；本项目为服务端部署、不对外分发二进制，上述许可证无实质合规约束。

- 扫描范围：后端 `pom.xml`、前端 `frontend/package-lock.json`。
- 被标记为 `restricted` 的 4 项及判定见 `docs/安全漏洞检测报告.md` 3.10：`logback`（LGPL-2.1）、`jakarta.annotation-api` 与 `jakarta.mail`（GPL-2.0-with-classpath-exception）。本项目为服务端部署、不对外分发二进制，上述许可证无实质合规约束。
- 若未来需闭源分发，可将 `logback` 替换为 Apache-2.0 的 `log4j2`。

## Backend (pom.xml)

| Package | License |
|---|---|
| `ch.qos.logback:logback-classic` | EPL-1.0 |
| `ch.qos.logback:logback-classic` | LGPL-2.1-only |
| `ch.qos.logback:logback-core` | EPL-1.0 |
| `ch.qos.logback:logback-core` | LGPL-2.1-only |
| `cn.hutool:hutool-captcha` | Mulan Permissive Software License，Version 2 |
| `cn.hutool:hutool-core` | Mulan Permissive Software License，Version 2 |
| `com.alibaba:easyexcel` | Apache-2.0 |
| `com.alibaba:easyexcel-core` | Apache-2.0 |
| `com.alibaba:easyexcel-support` | Apache-2.0 |
| `com.baomidou:mybatis-plus` | Apache-2.0 |
| `com.baomidou:mybatis-plus-annotation` | Apache-2.0 |
| `com.baomidou:mybatis-plus-core` | Apache-2.0 |
| `com.baomidou:mybatis-plus-extension` | Apache-2.0 |
| `com.baomidou:mybatis-plus-jsqlparser` | Apache-2.0 |
| `com.baomidou:mybatis-plus-jsqlparser-common` | Apache-2.0 |
| `com.baomidou:mybatis-plus-spring` | Apache-2.0 |
| `com.baomidou:mybatis-plus-spring-boot3-starter` | Apache-2.0 |
| `com.baomidou:mybatis-plus-spring-boot-autoconfigure` | Apache-2.0 |
| `com.example:ai-trial-platform` | Apache-2.0 |
| `com.fasterxml.jackson.core:jackson-annotations` | Apache-2.0 |
| `com.fasterxml.jackson.core:jackson-core` | Apache-2.0 |
| `com.fasterxml.jackson.core:jackson-databind` | Apache-2.0 |
| `com.fasterxml.jackson.datatype:jackson-datatype-jdk8` | Apache-2.0 |
| `com.fasterxml.jackson.datatype:jackson-datatype-jsr310` | Apache-2.0 |
| `com.fasterxml.jackson.module:jackson-module-parameter-names` | Apache-2.0 |
| `com.fasterxml:classmate` | Apache-2.0 |
| `com.github.jsqlparser:jsqlparser` | Apache-2.0 |
| `com.github.jsqlparser:jsqlparser` | GNU Library or Lesser General Public License (LGPL) V2.1 |
| `com.github.virtuald:curvesapi` | BSD-3-Clause |
| `com.mysql:mysql-connector-j` | The GNU General Public License, v2 with Universal FOSS Exception, v1.0 |
| `com.sun.istack:istack-commons-runtime` | BSD-3-Clause |
| `com.zaxxer:HikariCP` | Apache-2.0 |
| `com.zaxxer:SparseBitSet` | Apache-2.0 |
| `commons-codec:commons-codec` | Apache-2.0 |
| `commons-io:commons-io` | Apache-2.0 |
| `io.jsonwebtoken:jjwt-api` | Apache-2.0 |
| `io.jsonwebtoken:jjwt-impl` | Apache-2.0 |
| `io.jsonwebtoken:jjwt-jackson` | Apache-2.0 |
| `io.micrometer:micrometer-commons` | Apache-2.0 |
| `io.micrometer:micrometer-core` | Apache-2.0 |
| `io.micrometer:micrometer-jakarta9` | Apache-2.0 |
| `io.micrometer:micrometer-observation` | Apache-2.0 |
| `jakarta.activation:jakarta.activation-api` | BSD-3-Clause |
| `jakarta.annotation:jakarta.annotation-api` | EPL-2.0 |
| `jakarta.annotation:jakarta.annotation-api` | GPL-2.0-with-classpath-exception |
| `jakarta.validation:jakarta.validation-api` | Apache-2.0 |
| `jakarta.xml.bind:jakarta.xml.bind-api` | BSD-3-Clause |
| `javax.cache:cache-api` | Apache-2.0 |
| `org.apache.commons:commons-collections4` | Apache-2.0 |
| `org.apache.commons:commons-compress` | Apache-2.0 |
| `org.apache.commons:commons-csv` | Apache-2.0 |
| `org.apache.commons:commons-math3` | Apache-2.0 |
| `org.apache.logging.log4j:log4j-api` | Apache-2.0 |
| `org.apache.logging.log4j:log4j-to-slf4j` | Apache-2.0 |
| `org.apache.poi:poi` | Apache-2.0 |
| `org.apache.poi:poi-ooxml` | Apache-2.0 |
| `org.apache.poi:poi-ooxml-lite` | Apache-2.0 |
| `org.apache.tomcat.embed:tomcat-embed-core` | Apache-2.0 |
| `org.apache.tomcat.embed:tomcat-embed-el` | Apache-2.0 |
| `org.apache.tomcat.embed:tomcat-embed-websocket` | Apache-2.0 |
| `org.apache.xmlbeans:xmlbeans` | Apache-2.0 |
| `org.aspectj:aspectjweaver` | EPL-2.0 |
| `org.eclipse.angus:angus-activation` | BSD-3-Clause |
| `org.eclipse.angus:jakarta.mail` | BSD-3-Clause |
| `org.eclipse.angus:jakarta.mail` | EPL-2.0 |
| `org.eclipse.angus:jakarta.mail` | GPL-2.0-with-classpath-exception |
| `org.ehcache:ehcache` | Apache-2.0 |
| `org.glassfish.jaxb:jaxb-core` | BSD-3-Clause |
| `org.glassfish.jaxb:jaxb-runtime` | BSD-3-Clause |
| `org.glassfish.jaxb:txw2` | BSD-3-Clause |
| `org.hdrhistogram:HdrHistogram` | BSD-2-Clause |
| `org.hdrhistogram:HdrHistogram` | CC0-1.0 |
| `org.hibernate.validator:hibernate-validator` | Apache-2.0 |
| `org.jboss.logging:jboss-logging` | Apache-2.0 |
| `org.latencyutils:LatencyUtils` | CC0-1.0 |
| `org.mybatis:mybatis` | Apache-2.0 |
| `org.mybatis:mybatis-spring` | Apache-2.0 |
| `org.slf4j:jul-to-slf4j` | MIT |
| `org.slf4j:slf4j-api` | MIT |
| `org.springframework.boot:spring-boot` | Apache-2.0 |
| `org.springframework.boot:spring-boot-actuator` | Apache-2.0 |
| `org.springframework.boot:spring-boot-actuator-autoconfigure` | Apache-2.0 |
| `org.springframework.boot:spring-boot-autoconfigure` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-actuator` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-aop` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-jdbc` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-json` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-logging` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-mail` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-security` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-tomcat` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-validation` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-web` | Apache-2.0 |
| `org.springframework.boot:spring-boot-starter-websocket` | Apache-2.0 |
| `org.springframework.security:spring-security-config` | Apache-2.0 |
| `org.springframework.security:spring-security-core` | Apache-2.0 |
| `org.springframework.security:spring-security-crypto` | Apache-2.0 |
| `org.springframework.security:spring-security-web` | Apache-2.0 |
| `org.springframework:spring-aop` | Apache-2.0 |
| `org.springframework:spring-beans` | Apache-2.0 |
| `org.springframework:spring-context` | Apache-2.0 |
| `org.springframework:spring-context-support` | Apache-2.0 |
| `org.springframework:spring-core` | Apache-2.0 |
| `org.springframework:spring-expression` | Apache-2.0 |
| `org.springframework:spring-jcl` | Apache-2.0 |
| `org.springframework:spring-jdbc` | Apache-2.0 |
| `org.springframework:spring-messaging` | Apache-2.0 |
| `org.springframework:spring-tx` | Apache-2.0 |
| `org.springframework:spring-web` | Apache-2.0 |
| `org.springframework:spring-webmvc` | Apache-2.0 |
| `org.springframework:spring-websocket` | Apache-2.0 |
| `org.yaml:snakeyaml` | Apache-2.0 |

## Frontend (package-lock.json)

| Package | License |
|---|---|
| `@babel/helper-string-parser` | MIT |
| `@babel/helper-validator-identifier` | MIT |
| `@babel/parser` | MIT |
| `@babel/types` | MIT |
| `@ctrl/tinycolor` | MIT |
| `@element-plus/icons-vue` | MIT |
| `@floating-ui/core` | MIT |
| `@floating-ui/dom` | MIT |
| `@floating-ui/utils` | MIT |
| `@jridgewell/sourcemap-codec` | MIT |
| `@sxzz/popperjs-es` | MIT |
| `@types/lodash` | MIT |
| `@types/lodash-es` | MIT |
| `@types/web-bluetooth` | MIT |
| `@vue/compiler-core` | MIT |
| `@vue/compiler-dom` | MIT |
| `@vue/compiler-sfc` | MIT |
| `@vue/compiler-ssr` | MIT |
| `@vue/devtools-api` | MIT |
| `@vue/devtools-kit` | MIT |
| `@vue/devtools-shared` | MIT |
| `@vue/reactivity` | MIT |
| `@vue/runtime-core` | MIT |
| `@vue/runtime-dom` | MIT |
| `@vue/server-renderer` | MIT |
| `@vue/shared` | MIT |
| `@vueuse/core` | MIT |
| `@vueuse/metadata` | MIT |
| `@vueuse/shared` | MIT |
| `agent-base` | MIT |
| `asynckit` | MIT |
| `async-validator` | MIT |
| `axios` | MIT |
| `birpc` | MIT |
| `call-bind-apply-helpers` | MIT |
| `combined-stream` | MIT |
| `csstype` | MIT |
| `dayjs` | MIT |
| `debug` | MIT |
| `delayed-stream` | MIT |
| `dunder-proto` | MIT |
| `echarts` | Apache-2.0 |
| `element-plus` | MIT |
| `entities` | BSD-2-Clause |
| `es-define-property` | MIT |
| `es-errors` | MIT |
| `es-object-atoms` | MIT |
| `es-set-tostringtag` | MIT |
| `estree-walker` | MIT |
| `follow-redirects` | MIT |
| `form-data` | MIT |
| `function-bind` | MIT |
| `get-intrinsic` | MIT |
| `get-proto` | MIT |
| `gopd` | MIT |
| `hasown` | MIT |
| `has-symbols` | MIT |
| `has-tostringtag` | MIT |
| `hookable` | MIT |
| `https-proxy-agent` | MIT |
| `lodash` | MIT |
| `lodash-es` | MIT |
| `lodash-unified` | MIT |
| `magic-string` | MIT |
| `math-intrinsics` | MIT |
| `memoize-one` | MIT |
| `mime-db` | MIT |
| `mime-types` | MIT |
| `ms` | MIT |
| `nanoid` | MIT |
| `normalize-wheel-es` | BSD-3-Clause |
| `nostics` | MIT |
| `perfect-debounce` | MIT |
| `picocolors` | ISC |
| `pinia` | MIT |
| `postcss` | MIT |
| `proxy-from-env` | MIT |
| `source-map-js` | BSD-3-Clause |
| `tslib` | 0BSD |
| `typescript` | Apache-2.0 |
| `vue` | MIT |
| `vue-component-type-helpers` | MIT |
| `vue-router` | MIT |
| `zrender` | BSD-3-Clause |


## ASR sidecar（`asr-service/package.json`，2026-12-08）

| Package / Asset | License |
|---|---|
| `sherpa-onnx-node` 1.13.8 | Apache-2.0 |
| `sherpa-onnx-win-x64` 原生包 | Apache-2.0 |
| SenseVoiceSmall int8 模型（`model.int8.onnx`） | 以模型仓库（csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17）许可证为准；权重不提交仓库 |
| Silero VAD 模型（`silero_vad.onnx`） | 以模型仓库许可证为准；权重不提交仓库 |

> Windows 上 ASR sidecar 仅用于本地/演示环境，模型文件与 `node_modules/` 均已 gitignore。
