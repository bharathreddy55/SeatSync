package com.seatsync.eventservice.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

public class EventRequest {
    public static final int MAX_ROWS = 100;
    public static final int MAX_COLUMNS = 200;
    public static final int MAX_SEATS = 10_000;

    @NotBlank(message = "Enter an event title.")
    @Size(max = 255, message = "Use no more than 255 characters.")
    private String title;
    @NotNull(message = "Select a venue.")
    @Positive(message = "Select a valid venue.")
    private Long venueId;
    @NotNull(message = "Enter an event date.")
    private LocalDate date;
    @NotNull(message = "Enter a start time in UTC.")
    private LocalTime time;
    @Size(max = 1000, message = "Use no more than 1,000 characters.")
    private String description;
    private BigDecimal price;
    @NotNull(message = "Enter the number of rows.")
    @Positive(message = "Enter at least one row.")
    @Max(value = MAX_ROWS, message = "Use no more than 100 rows.")
    private Integer rows;
    @NotNull(message = "Enter the number of columns.")
    @Positive(message = "Enter at least one column.")
    @Max(value = MAX_COLUMNS, message = "Use no more than 200 columns.")
    private Integer cols;

    public EventRequest() {}

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Long getVenueId() { return venueId; }
    public void setVenueId(Long venueId) { this.venueId = venueId; }
    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }
    public LocalTime getTime() { return time; }
    public void setTime(LocalTime time) { this.time = time; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public Integer getRows() { return rows; }
    public void setRows(Integer rows) { this.rows = rows; }
    public Integer getCols() { return cols; }
    public void setCols(Integer cols) { this.cols = cols; }
}
