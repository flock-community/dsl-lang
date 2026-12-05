// A Wirespec specification, written as a DSL: every construct of the Wirespec language has a keyword in
// .dsl/wirespec.json. Above each definition is what it is in Wirespec.

// ---- The file header ----
// @spec:Description("Everything about todos")
// @spec:OpenAPIInfo(title: "Todo API", version: "1.0.0")
// @spec:OpenAPIServer("https://api.example.com/v1", description: "Production")
// @spec:OpenAPISecurity({ bearerAuth: ["todo:read", "todo:write"] })
// @file:Owner("todos")
spec("Description", "Everything about todos")
spec("OpenAPIInfo") {
    parameter("title", "Todo API")
    parameter("version", "1.0.0")
}
spec("OpenAPIServer", "https://api.example.com/v1") {
    parameter("description", "Production")
}
spec("OpenAPISecurity") {
    dict("default") {
        array("bearerAuth") {
            item("todo:read")
            item("todo:write")
        }
    }
}
file("Owner", "todos")

// ---- Refined types ----
// /* The id of a todo: eight hexadecimal digits. */
// type TodoId = String(/^[0-9a-f]{8}$/g)
refined("TodoId", "String(/^[0-9a-f]{8}\$/g)") {
    comment("The id of a todo: eight hexadecimal digits.")
}
// type Email = String(email)
refined("Email", "String(email)")
// type Priority = Integer(1, 5)
refined("Priority", "Integer(1, 5)")
// type Progress = Number(0.0, _)
refined("Progress", "Number(0.0, _)")

// ---- Enums ----
// @Description("How far a todo is.")
// enum Status { OPEN, IN_PROGRESS, DONE }
enum("Status") {
    annotation("Description", "How far a todo is.")
    entry("OPEN")
    entry("IN_PROGRESS")
    entry("DONE")
}

// ---- Parts ----
// part Audited { createdAt: String(date-time), updatedAt: String?(date-time) }
part("Audited") {
    field("createdAt", "String(date-time)")
    field("updatedAt", "String?(date-time)")
}
// part Paging { page: Integer, size: Integer }
part("Paging") {
    field("page", "Integer")
    field("size", "Integer")
}
// part Tracing { `X-Request-Id`: String }
part("Tracing") {
    field("`X-Request-Id`", "String")
}

// ---- Types ----
// @Tag("todos")
// /* Something to do. */
// type Todo {
//     ...Audited,
//     id: TodoId,
//     @Description("What there is to do") name: String,
//     status: Status = OPEN,
//     priority: Priority,
//     estimate: Number32 = 1.5,
//     done: Boolean = false,
//     owner: Email?,
//     tags: String[],
//     labels: {String},
//     attachment: Bytes?,
//     extra: Any?
// }
type("Todo") {
    comment("Something to do.")
    annotation("Tag", "todos")
    spread("Audited")
    field("id", "TodoId")
    field("name", "String") {
        annotation("Description", "What there is to do")
    }
    field("status", "Status") { default(OPEN) }
    field("priority", "Priority")
    field("estimate", "Number32") { default(1.5) }
    field("done", "Boolean") { default(false) }
    field("owner", "Email?")
    field("tags", "String[]")
    field("labels", "{String}")
    field("attachment", "Bytes?")
    field("extra", "Any?")
}
// type TodoInput { name: String, priority: Priority? }
type("TodoInput") {
    field("name", "String")
    field("priority", "Priority?")
}
// type Problem { code: Integer32, message: String }
type("Problem") {
    field("code", "Integer32")
    field("message", "String")
}

// ---- Unions ----
// type TodoResult = Todo | Problem
union("TodoResult") {
    member("Todo")
    member("Problem")
}

// ---- Endpoints ----
// /* Every todo, a page at a time. */
// endpoint GetTodos GET /todos ? {...Paging, done: Boolean?} # {...Tracing} -> {
//     200 -> Todo[] # {total: Integer}
// }
endpoint("GetTodos") {
    comment("Every todo, a page at a time.")
    method("GET")
    path { segment("todos") }
    query {
        spread("Paging")
        field("done", "Boolean?")
    }
    headers { spread("Tracing") }
    response(200, "Todo[]") {
        headers { field("total", "Integer") }
    }
}
// endpoint GetTodo GET /todos/{id: TodoId} -> {
//     200 -> Todo
//     @Description("There is no todo with this id") 404 -> Problem
// }
endpoint("GetTodo") {
    method("GET")
    path {
        segment("todos")
        param("id", "TodoId")
    }
    response(200, "Todo")
    response(404, "Problem") {
        annotation("Description", "There is no todo with this id")
    }
}
// @OpenAPISecurity("bearerAuth")
// endpoint PostTodo POST TodoInput /todos -> {
//     201 -> Todo
//     400 -> Problem
// }
endpoint("PostTodo") {
    annotation("OpenAPISecurity", "bearerAuth")
    method("POST")
    request("TodoInput")
    path { segment("todos") }
    response(201, "Todo")
    response(400, "Problem")
}
// endpoint DeleteTodo DELETE /todos/{id: TodoId} -> {
//     204 -> Unit
// }
endpoint("DeleteTodo") {
    method("DELETE")
    path {
        segment("todos")
        param("id", "TodoId")
    }
    response(204, "Unit")
}
// endpoint Health GET / -> {
//     200 -> Unit
// }
endpoint("Health") {
    method("GET")
    path { segment("") }
    response(200, "Unit")
}

// ---- Channels ----
// /* Every change of a todo. */
// channel TodoChanged -> Todo
channel("TodoChanged", "Todo") {
    comment("Every change of a todo.")
}

// ---- Rpcs ----
// rpc FindTodos { ...Paging, status: Status = OPEN } -> Todo[] ! Problem
rpc("FindTodos") {
    spread("Paging")
    field("status", "Status") { default(OPEN) }
    result("Todo[]")
    error("Problem")
}
