package edu.ncku.faqchatbot.controller;

import edu.ncku.faqchatbot.model.RouteRequest;
import edu.ncku.faqchatbot.model.RouteResponse;
import edu.ncku.faqchatbot.service.DepartmentRouter;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/route")
public class RouteController {

    private final DepartmentRouter departmentRouter;

    public RouteController(DepartmentRouter departmentRouter) {
        this.departmentRouter = departmentRouter;
    }

    @PostMapping
    public ResponseEntity<RouteResponse> route(@Valid @RequestBody RouteRequest request) {
        return ResponseEntity.ok(departmentRouter.route(request.message()));
    }
}
