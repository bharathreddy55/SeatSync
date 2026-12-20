package com.seatsync.eventservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public class VenueRequest {
    @NotBlank(message = "Enter a venue name.")
    @Size(max = 255, message = "Use no more than 255 characters.")
    private String name;
    @NotBlank(message = "Enter a venue location.")
    @Size(max = 255, message = "Use no more than 255 characters.")
    private String location;
    @NotNull(message = "Enter the venue capacity.")
    @Positive(message = "Venue capacity must be at least one.")
    private Integer capacity;

    public VenueRequest() {}

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public Integer getCapacity() { return capacity; }
    public void setCapacity(Integer capacity) { this.capacity = capacity; }
}
