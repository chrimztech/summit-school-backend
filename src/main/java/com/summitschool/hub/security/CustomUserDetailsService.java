package com.summitschool.hub.security;

import com.summitschool.hub.entity.AppUser;
import com.summitschool.hub.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final AppUserRepository userRepository;

    // Accepts an email, or a phone number that belongs to exactly one account. A phone shared by
    // several accounts (common within a household) is resolved earlier, in AuthService.login,
    // by checking the password; here it is simply "not found" rather than a 500.
    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String identifier) throws UsernameNotFoundException {
        AppUser user = userRepository.findByEmail(identifier).orElse(null);
        if (user == null && PhoneNumbers.looksLikePhone(identifier)) {
            var keys = PhoneNumbers.lookupKeys(identifier);
            List<AppUser> matches = keys.isEmpty() ? List.of() : userRepository.findAllByPhoneDigits(keys);
            if (matches.size() == 1) user = matches.get(0);
        }
        if (user == null) throw new UsernameNotFoundException("User not found");
        return new CustomUserDetails(user);
    }
}
