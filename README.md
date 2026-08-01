# JD2M — Java Decompile to Maven

> JD2M 是 [SoCscan](https://github.com/s0lowalker/SoCscan)（字节码静态审计工具）的反编译引擎，独立发布以便复用。

基于 CFR + ASM 的命令行 Java 反编译器，支持将 `.class` / `.jar` / `.war` / 目录反编译为可直接导入 IDE 的 Maven 项目，适配 CTF 逆向场景。

## 快速开始

### 构建

```bash
mvn clean package -DskipTests
# 输出: target/JD2M-1.0-SNAPSHOT.jar
```

### 使用

```bash
# 反编译 jar 为 Maven 项目
java -jar JD2M.jar d app.jar --maven

# 反编译单个 class
java -jar JD2M.jar d Foo.class -o ./output

# 反编译整个目录
java -jar JD2M.jar d ./classes/ -o ./src

# 提取字符串（CTF 常用）
java -jar JD2M.jar s challenge.jar --min-length 6

# 导出 Spring Boot jar 为 Maven 项目
java -jar JD2M.jar project spring-app.jar -o ./maven-proj
```

### 输出结构

```
output/
├── pom.xml                        # 原始提取或自动生成
├── src/main/java/                 # 反编译的 Java 源码
│   └── com/example/...
└── src/main/resources/            # 资源文件
    ├── application.yml
    └── static/
```

### 帮助

```bash
java -jar JD2M.jar help
java -jar JD2M.jar version
```

## 架构

```
┌─────────────────────────────────────────────────────────┐
│                      Main.java                          │
│           CLI 入口：子命令路由 + 参数解析                    │
├─────────────────────────────────────────────────────────┤
│                                                         │
│  ┌──────────────────┐  ┌──────────────────┐             │
│  │  Decompiler.java  │  │ StringExtractor  │             │
│  │  核心反编译引擎     │  │  字节码字符串提取  │             │
│  │                   │  │                  │             │
│  │  · 逐类容错反编译   │  │  · 常量池扫描     │             │
│  │  · Maven 项目导出  │  │  · LDC 指令收集   │             │
│  │  · Spring Boot 适配│  │  · 注解值提取     │             │
│  │  · pom.xml 自动生成 │  │  · invokedynamic │             │
│  │  · Unicode 转中文  │  │                  │             │
│  └──────┬───────────┘  └───────┬──────────┘             │
│         │                      │                         │
│         ▼                      ▼                         │
│  ┌──────────────┐    ┌──────────────────┐               │
│  │ CFR (0.152)  │    │  ASM (9.6)       │               │
│  │ · 字节码→Java │    │  · ClassReader    │               │
│  │ · 反混淆      │    │  · ClassVisitor   │               │
│  │ · 控制流还原  │    │  · MethodVisitor  │               │
│  └──────────────┘    └──────────────────┘               │
│                                                         │
├─────────────────────────────────────────────────────────┤
│                    Unicode2CN.java                       │
│              Unicode 转义符 → 中文字符                     │
├─────────────────────────────────────────────────────────┤
│                    Hutool (5.8.23)                        │
│              FileUtil / 线程池 / IO 工具                   │
└─────────────────────────────────────────────────────────┘
```

**核心设计决策：**

| 决策         | 方案                               | 原因                                             |
| ------------ | ---------------------------------- | ------------------------------------------------ |
| 反编译引擎   | CFR（单一引擎）                    | CFR 在 Java 反编译领域质量和准确率最高           |
| 字节码分析   | ASM ClassVisitor 模式              | 高性能事件驱动遍历，避免全量加载                 |
| 容错策略     | 逐类独立 try-catch                 | CTF 场景下混淆/损坏类常见，单类失败不中断全局    |
| Jar 处理     | 解压到临时目录 → 逐类反编译 → 清理 | 确保每个 .class 文件被独立处理，混淆类不影响其他 |
| 项目结构输出 | 标准 Maven 目录布局                | 直接 `mvn compile` 或在 IDE 中导入               |
| 打包方式     | maven-shade-plugin (fat jar)       | 单文件分发，无需依赖目录                         |

## 功能列表

### 1. 反编译 (decompile / d)

| 输入类型                 | 说明                           |
| ------------------------ | ------------------------------ |
| `.class` 单个文件        | 直接反编译为 .java             |
| `.jar` / `.war` / `.ear` | 解压后逐类反编译               |
| 目录                     | 递归扫描所有 .class 并反编译   |
| Spring Boot fat jar      | 自动识别 BOOT-INF/classes 结构 |

### 2. Maven 项目导出 (--maven / project 命令)

| 能力             | 说明                                                  |
| ---------------- | ----------------------------------------------------- |
| 提取原始 pom.xml | 从 jar 内 META-INF/maven/ 提取                        |
| 自动生成 pom.xml | jar 无 pom.xml 时根据包结构推断 groupId/artifactId    |
| 资源文件提取     | 非 class 文件提取到 src/main/resources/               |
| Spring Boot 适配 | 自动剥离 BOOT-INF/classes/ 前缀，提取 application.yml |

### 3. 字符串提取 (strings / s)

| 能力          | 说明                                   |
| ------------- | -------------------------------------- |
| 常量池扫描    | ClassReader 遍历 UTF-8 常量            |
| LDC 指令收集  | 提取所有 LDC 加载的字符串字面量        |
| 注解值提取    | 提取注解中的字符串值                   |
| invokedynamic | 提取 lambda 和字符串拼接中的隐藏字符串 |
| 最小长度过滤  | --min-length 参数过滤短字符串          |
| 多格式支持    | .class / .jar / 目录                   |

### 4. 工程化

| 能力           | 说明                                 |
| -------------- | ------------------------------------ |
| Unicode 转中文 | CFR 输出的 `\uXXXX` 自动还原为中文   |
| 容错反编译     | 逐类 try-catch，失败类单独列出不中断 |
| 进度报告       | 大批量反编译时显示进度和失败统计     |
| Fat jar 分发   | maven-shade-plugin 打包为单文件      |

## 与直接使用 CFR 对比

JD2M 底层使用 CFR 引擎，但作为上层工具提供了 CFR 不具备的项目级能力：

| 维度                | CFR 命令行                                             | JD2M                                      |
| ------------------- | ------------------------------------------------------ | ----------------------------------------- |
| **输出形式**        | 零散 .java 文件                                        | 标准 Maven 项目（pom.xml + 资源文件）     |
| **IDE 导入**        | 需手动创建项目                                         | 直接 `File → Open`                        |
| **Spring Boot jar** | 需手动剥离 BOOT-INF 路径                               | 自动识别 + 路径剥离 + 提取 Start-Class    |
| **损坏/混淆类容错** | 一个 class 失败则整个 jar 失败                         | 逐类独立 try-catch，仅跳过失败类          |
| **pom.xml**         | 不支持                                                 | 自动提取或根据包结构智能生成              |
| **资源文件**        | 不处理                                                 | 自动提取到 src/main/resources/            |
| **字符串提取**      | 无                                                     | 完整实现（常量池/LDC/注解/invokedynamic） |
| **Unicode → 中文**  | 输出 `\uXXXX` 转义符                                   | 自动还原为可读中文                        |
| **进度与失败报告**  | 无                                                     | 进度显示 + 失败类列表                     |
| **分发形式**        | 库（需自行集成）                                       | 单文件 fat jar，开箱即用                  |
| **命令行**          | 复杂参数（`--caseinsensitivefs true --outputdir ...`） | 简洁子命令（`d app.jar --maven`）         |