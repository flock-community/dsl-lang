// What the playground opens with: a schema that uses every part a schema has, and a script that satisfies it.

export const schema = `{
  "root": ["service"],
  "keywords": {
    "service": {
      "description": "A service, and what it runs with.",
      "arguments": ["string"],
      "block": ["replicas", "strict", "uses", "env", "routes"],
      "required": ["routes"],
      "single": ["replicas", "strict", "routes"]
    },
    "replicas": {
      "description": "How many instances of the service run.",
      "arguments": ["number"]
    },
    "strict": {
      "description": "Refuses a request the service does not know.",
      "arguments": []
    },
    "uses": {
      "description": "A class of another service that this one calls.",
      "arguments": ["string"]
    },
    "env": {
      "description": "A variable of the environment, and its value.",
      "arguments": ["string", "any"]
    },
    "routes": {
      "description": "The requests the service answers.",
      "block": ["get", "post"]
    },
    "get": {
      "description": "A request that reads.",
      "arguments": ["string"],
      "block": ["cache"],
      "single": ["cache"]
    },
    "post": {
      "description": "A request that writes, and whether it needs a login.",
      "arguments": ["string", "boolean"]
    },
    "cache": {
      "description": "For how many seconds an answer is kept.",
      "arguments": ["number"]
    }
  }
}
`;

export const script = `// The services of a shop, and what they may use.
// Change something: remove routes, write replicas twice, or
// press Ctrl+Space in a block to see what fits there.
service("orders") {
    replicas(3)
    strict
    uses("community.flock.payments.PaymentClient")
    env("REGION", "eu-west-1")
    env("TIMEOUT", 2.5)

    routes {
        get("/orders") {
            cache(60)
        }
        get("/orders/{id}")
        post("/orders", auth = true)
    }
}

service("payments") {
    routes {
        /* Paying needs a login */
        post("/payments", auth = true)
    }
}
`;
