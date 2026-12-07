// What the playground opens with: a schema that uses every part a schema has, and a script that satisfies it.

export const schema = `{
  "root": ["service"],
  "types": {
    "method": {
      "description": "How the request is made.",
      "enum": ["GET", "POST", "PUT", "DELETE"]
    }
  },
  "keywords": {
    "service": {
      "description": "A service, and what it runs with.",
      "arguments": [{ "name": "name", "type": "name" }],
      "block": ["replicas", "strict", "uses", "env", "database", "routes"],
      "required": ["routes"],
      "single": ["replicas", "strict", "routes"]
    },
    "replicas": {
      "description": "How many instances of the service run.",
      "arguments": [{ "name": "count", "type": "number" }]
    },
    "strict": {
      "description": "Refuses a request the service does not know.",
      "arguments": []
    },
    "uses": {
      "description": "Another service that this one calls.",
      "arguments": [{ "name": "service", "ref": "service" }]
    },
    "env": {
      "description": "A variable of the environment, and its value.",
      "arguments": [
        { "name": "name", "type": "string" },
        { "name": "value", "type": "any" }
      ]
    },
    "database": {
      "description": "A database of the service.",
      "arguments": [
        { "name": "name", "type": "name" },
        { "name": "engine", "enum": ["postgres", "mysql"], "optional": true }
      ]
    },
    "routes": {
      "description": "The requests the service answers.",
      "block": ["route"]
    },
    "route": {
      "description": "A request, and what it needs.",
      "arguments": [
        { "name": "method", "type": "method" },
        { "name": "path", "type": "string" },
        { "name": "auth", "type": "boolean", "optional": true },
        { "name": "stores", "ref": "database", "optional": true }
      ],
      "block": ["cache"],
      "single": ["cache"]
    },
    "cache": {
      "description": "For how many seconds an answer is kept.",
      "arguments": [{ "name": "seconds", "type": "number" }]
    }
  }
}
`;

export const script = `// The services of a shop. The arguments are checked: a value
// between quotes is a string, and service["payments"] refers to
// the statement of that keyword with that name. Ctrl-click it to
// go there, or press Ctrl+Space between parentheses to see what
// fits there.
service("payments") {
    database("ledger", engine = "postgres")

    routes {
        /* Paying needs a login */
        route("POST", "/payments", auth = true, stores = database["ledger"])
    }
}

service("orders") {
    replicas(3)
    strict
    uses(service["payments"])
    env("REGION", "eu-west-1")
    env("TIMEOUT", 2.5)
    database("main")

    routes {
        route("GET", "/orders") {
            cache(60)
        }
        route("GET", "/orders/{id}")
        route("POST", "/orders", auth = true, stores = service["orders"].database["main"])
    }
}
`;
