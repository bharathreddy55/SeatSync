package com.seatsync.eventservice.controller;

import com.seatsync.eventservice.security.EventAccess;
import com.seatsync.eventservice.service.EventService;
import com.seatsync.eventservice.service.VenueService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({EventController.class, VenueController.class})
class CreationValidationTests {
    @Autowired
    private MockMvc mvc;

    @MockBean
    private EventAccess access;
    @MockBean
    private EventService events;
    @MockBean
    private VenueService venues;

    @Test
    void invalidVenueReturnsFieldErrorsBeforeCreatingIt() throws Exception {
        mvc.perform(post("/api/venues").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"  ","capacity":0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").isString())
                .andExpect(jsonPath("$.fields.location").isString())
                .andExpect(jsonPath("$.fields.capacity").isString());
        verifyNoInteractions(venues);
    }

    @Test
    void eventRequiresScheduleAndBoundedLayout() throws Exception {
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":" ","venueId":0,"rows":101,"cols":0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.title").isString())
                .andExpect(jsonPath("$.fields.venueId").isString())
                .andExpect(jsonPath("$.fields.date").isString())
                .andExpect(jsonPath("$.fields.time").isString())
                .andExpect(jsonPath("$.fields.rows").isString())
                .andExpect(jsonPath("$.fields.cols").isString());
        verifyNoInteractions(events);
    }

    @Test
    void fractionalCapacityIsRejectedInsteadOfRounded() throws Exception {
        mvc.perform(post("/api/venues").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Hall","location":"City","capacity":40.5}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.capacity").isString());
        verifyNoInteractions(venues);
    }

    @Test
    void invalidEventDateReturnsDateFieldError() throws Exception {
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Show","venueId":1,"date":"2030-02-30","time":"12:30","rows":5,"cols":8}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.date").isString());
        verifyNoInteractions(events);
    }
}
