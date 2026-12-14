package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.*;
import com.peoplebase.api.attendance.service.AttendanceDeviceManagementService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AttendanceDeviceController {
 private final AttendanceDeviceManagementService service;
 @PostMapping("/api/me/attendance/devices") public Device register(@Valid @RequestBody Register input,Authentication actor){return service.register(input,actor.getName());}
 @GetMapping("/api/me/attendance/devices") public List<Device> own(@RequestParam(required=false) Long beforeId,@RequestParam(defaultValue="20") int limit,@RequestParam(required=false) String status,Authentication actor){return service.ownDevices(beforeId,limit,status,actor.getName());}
 @GetMapping("/api/me/attendance/device-readiness") public Readiness readiness(Authentication actor){return service.readiness(actor.getName());}
 @GetMapping("/api/me/attendance/devices/{deviceId}") public Device ownDevice(@PathVariable long deviceId,Authentication actor){return service.ownDevice(deviceId,actor.getName());}
 @GetMapping("/api/attendance/employees/{employee}/devices") public List<Device> devices(@PathVariable long employee,@RequestParam(required=false) Long beforeId,@RequestParam(defaultValue="20") int limit,Authentication actor){return service.devices(employee,beforeId,limit,actor.getName());}
 @PostMapping("/api/attendance/employees/{employee}/devices/{device}") public Device manage(@PathVariable long employee,@PathVariable long device,@Valid @RequestBody Manage input,Authentication actor){return service.manage(employee,device,input,actor.getName());}
 @GetMapping("/api/attendance/company-networks") public List<AllowedNetwork> networks(Authentication actor){return service.networks(actor.getName());}
 @PostMapping("/api/attendance/company-networks") public AllowedNetwork network(@Valid @RequestBody Network input,Authentication actor){return service.network(input,actor.getName());}
 @PostMapping("/api/attendance/company-networks/{network}/close") public AllowedNetwork close(@PathVariable long network,@Valid @RequestBody CloseNetwork input,Authentication actor){return service.closeNetwork(network,input,actor.getName());}
}
