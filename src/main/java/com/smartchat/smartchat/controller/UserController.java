package com.smartchat.smartchat.controller;

import com.smartchat.smartchat.dto.UpdateProfileRequest;
import com.smartchat.smartchat.dto.UserResponse;
import com.smartchat.smartchat.dto.UserSummary;
import com.smartchat.smartchat.service.PresenceService;
import com.smartchat.smartchat.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final PresenceService presenceService;

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal UserDetails user) {
        return userService.getProfile(user.getUsername());
    }

    @PutMapping("/me")
    public UserResponse updateProfile(@Valid @RequestBody UpdateProfileRequest request,
                                      @AuthenticationPrincipal UserDetails user) {
        return userService.updateProfile(user.getUsername(), request.bio());
    }

    /** multipart/form-data with the image in a part named "file". */
    @PostMapping(path = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UserResponse updateAvatar(@RequestPart("file") MultipartFile file,
                                     @AuthenticationPrincipal UserDetails user) {
        return userService.updateAvatar(user.getUsername(), file);
    }

    @DeleteMapping("/me/avatar")
    public UserResponse removeAvatar(@AuthenticationPrincipal UserDetails user) {
        return userService.removeAvatar(user.getUsername());
    }

    /** For starting a direct message: users whose name contains {@code q}. */
    @GetMapping("/search")
    public List<UserSummary> search(@RequestParam("q") String query, @AuthenticationPrincipal UserDetails user) {
        return userService.search(query, user.getUsername());
    }

    /** Another user's public profile card: avatar, bio, Premium badge. */
    @GetMapping("/{id:\\d+}")
    public UserSummary getUser(@PathVariable Long id) {
        return userService.getSummary(id);
    }

    /** Snapshot for the UI on load; live changes then arrive on /topic/presence. */
    @GetMapping("/online")
    public List<String> onlineUsers() {
        return presenceService.onlineUsernames();
    }
}
