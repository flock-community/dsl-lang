---
title: Arguments and references
description: What a keyword takes between its parentheses, of what type each argument is, and how one statement refers to another.
---

# Arguments and references

A schema says what each keyword takes between its parentheses. A script is checked against it: the number of
arguments, their names and the type of each. An argument can be one of a list of values, an enum, or a reference to
another statement of the script.

```json title=".dsl/shop.json"
{
  "root": ["service"],
  "types": {
    "method": { "enum": ["GET", "POST", "PUT", "DELETE"] }
  },
  "keywords": {
    "service": {
      "arguments": [{ "name": "name", "type": "name" }],
      "block": ["database", "uses", "route"]
    },
    "database": { "arguments": [{ "name": "name", "type": "name" }] },
    "uses": { "arguments": [{ "name": "service", "ref": "service" }] },
    "route": {
      "arguments": [
        { "name": "method", "type": "method" },
        { "name": "path", "type": "string" },
        { "name": "auth", "type": "boolean", "optional": true },
        { "name": "stores", "ref": "database", "optional": true }
      ]
    }
  }
}
```

```dsl title="shop.dsl"
service("payments") {
    database("ledger")
    route("POST", "/payments", auth = true, stores = database["ledger"])
}

service("orders") {
    uses(service["payments"])
    route("GET", "/orders")
}
```

## An argument

`arguments` is a list with an object for each argument, in the order a script gives them. `[]` says that the keyword
takes none. A keyword without `arguments` is free: it takes anything, and nothing of it is checked.

| Property | |
|---|---|
| `name` | The name of the argument. Every argument has one. |
| `type` | What it is: one of the [types](#types), or a name from `types` of the schema. |
| `enum` | The values that are allowed: strings, numbers or booleans. |
| `ref` | The keyword of which a statement is referred to, or a list of keywords. |
| `optional` | `true` when the argument may be left out. |
| `description` | Shown with the argument when it is completed. |

An argument has a `type`, an `enum` or a `ref`.

A script gives the arguments in the order of the schema, or by name. The name is optional where the order says
which argument it is:

```dsl
route("GET", "/orders", true)
route("GET", "/orders", auth = true)
route(path = "/orders", method = "GET")
```

## Types

| `type` | What a script writes | |
|---|---|---|
| `string` | `"eu-west-1"` | Text between quotes. |
| `number` | `3`, `2.5` | |
| `boolean` | `true`, `false` | |
| `name` | `"orders"` | A string that names the statement, so that another statement can [refer](#references) to it. Only the first argument of a keyword can be the name. |
| `any` | anything | The argument is not checked. |

**A value between quotes is always a string. A reference is written without quotes, with the keyword of what it
refers to.** So `uses("payments")` is never a reference, and `service(orders)` never names a service:

```dsl
service(orders) { }           // Expected a string: write "orders"
uses("payments")              // Expected a reference to a service: write service["payments"]
uses(payments)                // Expected a reference to a service: write service["payments"]
replicas("3")                 // Expected a number
```

## Enums

An `enum` lists the values an argument may have. Each is written as what it is: a string between quotes, a number
as a number.

```json
{ "name": "engine", "enum": ["postgres", "mysql"] }
{ "name": "retries", "enum": [0, 1, 3] }
```

```dsl
database("main", engine = "sqlite")   // "sqlite" is not allowed. Expected one of "postgres", "mysql"
```

An enum that more keywords use gets a name in `types`, at the top of the schema. That name is then a `type`:

```json
{
  "types": { "method": { "enum": ["GET", "POST"], "description": "How the request is made." } },
  "keywords": {
    "route": { "arguments": [{ "name": "method", "type": "method" }] }
  }
}
```

## References

A statement can be referred to when its keyword has an argument of the type `name`: `service("orders")` declares the
service `orders`. An argument with a `ref` refers to a statement, and always says of which keyword it is:

```dsl
service("orders") { }
service("billing") {
    uses(service["orders"])   // the service "orders"
    uses(service["ordres"])   // Unknown service 'ordres'. Declared: orders, billing
}
```

A step of a reference is the keyword of a statement, and which one it is:

| | |
|---|---|
| `service["orders"]` | The `service` with the name `orders`. |
| `route[0]` | The first `route`, counted from 0: for statements without a name. |
| `settings` | The one `settings` there is. |

A reference has to exist, and it has to be a statement of a keyword the `ref` names.

A name is of one statement of its keyword: two services cannot both be `orders`, wherever in the script they
stand. That is `'orders' is already declared as a service`. A service and a database can have the same name.

### Paths

A reference can be a path, with a dot between its steps. Each step goes into the block of the one before it:

```dsl
service("orders") {
    database("main")
    settings { timeout(30) }
}
service("billing") {
    settings { timeout(10) }
    route("POST", "/invoices", stores = service["orders"].database["main"])
    alert(after = service["billing"].settings.timeout)
}
```

- The first step is looked for in the whole script. A name is of one statement of its keyword, so `database["main"]`
  is enough: the path to it is not needed.
- A reference that can mean more than one statement is an error. Of several, the one that starts at the top of the
  script goes first.

```dsl
alert(after = timeout)                                        // 'timeout' is ambiguous: 2 statements are a 'timeout'
route("POST", "/a", stores = service["orders"].database["cache"])   // Unknown database 'cache'. Declared: main
route("POST", "/a", stores = service["orders"])               // Expected a reference to a database, but 'service["orders"]' is a service
```

### By its place

A block with several statements of one keyword that have no name takes an index: `route[0]` is the first `route` of
the block, `route[1]` the second.

```dsl
services {
    route { }
    route { }
}
run {
    item(services.route[0])       // the first route in services
    item(services.route[2])       // 'services' has 2 'route': the index goes from 0 to 1
    item(services.route)          // 'route' is ambiguous: 2 statements are a 'route'
}
```

- The index counts every statement of that keyword in the block, from 0, also those with a name.
- As the first step of a path, an index counts the statements at the top of the script: `services[0]`.
- A statement that is put before the others changes what an index means, and nothing warns for it: `route[0]` is
  then another route. A name does not have that, and a rename follows a name and not an index. Give a statement a
  name where you can.

References do not go from one script to another.

## In the editor

The language server knows what every reference points at, so an editor can go by them:

| | |
|---|---|
| Completion | Between the parentheses, what the argument takes: the values of an enum, `true` and `false`, the statements a reference may point at, each written with its keyword, and the names of the arguments that are not given yet. After the dot of a path, what the block of the step before it has, and after a `[`, the names and the places of the statements of that keyword. The list opens by itself after `(`, `,`, `.`, `[` and `"`. |
| Go to definition | From a reference, or a step of a path, to its statement. On the statement itself, to where it is referred to. |
| Find references | Every reference to a statement. |
| Rename | Changes the name of a statement and every reference to it by that name. |
| Hover | The keyword and the name of the statement a reference points at, and what the schema says of the keyword. |
| Highlighting | A value of an enum is an enum member. |

## What is checked

| Code | |
|---|---|
| `missing-argument` | An argument that is not optional is not given. |
| `unexpected-argument` | More arguments than the keyword takes. |
| `unknown-argument` | A name the keyword has no argument of. |
| `repeated-argument` | An argument that is given twice. |
| `invalid-argument` | A value of another type, or one that the enum does not have. |
| `unresolved-reference` | A reference to a statement there is not, or to one of another keyword. |
| `ambiguous-reference` | A reference that can mean more than one statement. |
| `duplicate-name` | A name that another statement of that keyword has already. |

A schema itself has to be right too. One with an argument without a name, a type there is not, a `ref` to a keyword
that is not in `keywords`, a `name` that is not the first argument, or a keyword that is not a name, is [not used](index.md#a-schema-that-cannot-be-used). The
name of a keyword starts with a letter or `_`, not with a digit.
