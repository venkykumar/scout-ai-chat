package com.example.scout.controller;

import com.example.scout.model.ServiceApi;
import com.example.scout.model.ServiceApi.Search;
import com.example.scout.model.ServiceApi.SearchResult;
import com.example.scout.rag.PolicyIndex;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static com.example.scout.model.Records.TODAY;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
public class PolicyController {
    private final PolicyIndex index;

    public PolicyController(PolicyIndex index) { this.index = index; }

    @PostMapping(value = ServiceApi.POLICY, consumes = "application/json")
    public SearchResult search(@RequestBody Search input) {
        if (input.query() == null) throw new ResponseStatusException(BAD_REQUEST);
        return new SearchResult(index.search(input.query(), TODAY, input.archiveOnly()).orElse(null));
    }
}
