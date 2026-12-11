package com.payflow.payments.api;

import com.payflow.payments.service.ReconcileService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

// not exposed through the ingress, only used inside the cluster / by jenkins
@RestController
public class InternalController {

    private final ReconcileService reconcile;

    public InternalController(ReconcileService reconcile) {
        this.reconcile = reconcile;
    }

    @GetMapping("/internal/reconcile")
    public Map<String, Object> reconcile() {
        return reconcile.reconcile();
    }
}
