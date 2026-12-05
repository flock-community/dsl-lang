---
title: Java
description: The dsl-lang library for Java and Kotlin, on Maven Central.
---

# Java

`community.flock.dsl:dsl-lang` on Maven Central, for Java 17 and later. It needs the Kotlin standard library and
nothing else.

## Install

With Maven:

```xml title="pom.xml"
<dependency>
    <groupId>community.flock.dsl</groupId>
    <artifactId>dsl-lang</artifactId>
    <version>{{DSL_LANG_VERSION}}</version>
</dependency>
```

With Gradle:

```kotlin title="build.gradle.kts"
implementation("community.flock.dsl:dsl-lang:{{DSL_LANG_VERSION}}")
```

## Read a script

```dsl title="services.dsl"
service("orders") {
    replicas(3)
    routes {
        post("/orders", auth = true)
    }
}
```

```java
import community.flock.dsl.language.Dsl;
import community.flock.dsl.language.DslCall;
import community.flock.dsl.language.DslFile;
import community.flock.dsl.language.DslValue;

DslFile file = Dsl.parse(Path.of("services.dsl")).requireValid();

for (DslCall service : file.calls("service")) {
    String name = service.argument(0).asString();                      // "orders"
    int replicas = service.call("replicas").argument(0).asInt();       // 3
    for (DslCall route : service.allCalls("post")) {
        String path = route.argument(0).asString();                    // "/orders"
        DslValue auth = route.argument("auth");                        // null when the call does not have it
        boolean secured = auth != null && auth.asBoolean();            // true
    }
}
```

## Parsing

`Dsl.parse` takes a `Path` or the text. It never fails on what is in a script: a script with mistakes gives
`getProblems()`, and everything that could still be read.

| Method | |
|---|---|
| `isValid()` | Whether the script has no errors. |
| `requireValid()` | Gives the file, or throws a `DslSyntaxException` with the problems. |
| `getProblems()` | The problems of the script. |
| `getComments()` | The comments of the file. |

## Finding things

| Method | |
|---|---|
| `calls()` | The calls directly in a file, a block or the block of a call. |
| `calls(name)` | Those of one function. |
| `call(name)` | The first of them. |
| `allCalls()` | Every call, however deep. |
| `argument(index)`, `argument(name)` | The value of an argument, or `null` when the call does not have it. |

## Values

A `DslValue` is one of:

| Class | Written as |
|---|---|
| `DslCall` | `post("/orders") { }` |
| `DslString` | `"text"`, `"""text"""` |
| `DslNumber` | `3`, `1_000`, `0xFF`, `1.5` |
| `DslBoolean` | `true`, `false` |
| `DslNull` | `null` |
| `DslName` | `STRICT` |
| `DslQualified` | `Level.STRICT` |
| `DslBlock` | `{ }` |

`asString()`, `asInt()`, `asLong()`, `asDouble()`, `asBoolean()` and `asCall()` give `null` for a value that is
something else.

Every value has its `getRange()`, with lines and columns that count from 1, and its `getSource()`, how it is
written in the script.

## Kotlin

From Kotlin it is the same library; `parseDsl(text)` is there next to `Dsl.parse`.
