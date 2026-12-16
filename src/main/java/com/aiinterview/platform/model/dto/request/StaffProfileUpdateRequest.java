package com.aiinterview.platform.model.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public class StaffProfileUpdateRequest {

    @NotBlank
    @Size(max = 200)
    private String fullName;

    @Size(max = 20)
    private String phone;

    private boolean phoneProvided;

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPhone() {
        return phone;
    }

    @JsonSetter("phone")
    public void setPhone(String phone) {
        this.phoneProvided = true;
        this.phone = phone == null ? null : phone.trim();
    }

    public boolean isPhoneProvided() {
        return phoneProvided;
    }
}
