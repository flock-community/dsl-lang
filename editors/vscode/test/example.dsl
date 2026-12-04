// Services and what they may use
service("orders") {
    replicas(3)
    uses("community.flock.payments.PaymentClient")
    routes {
        get("/orders")
        post("/orders", auth = true)
    }
}
