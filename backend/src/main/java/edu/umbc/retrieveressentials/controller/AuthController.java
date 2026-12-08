package edu.umbc.retrieveressentials.controller;
import edu.umbc.retrieveressentials.security.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/auth")
public class AuthController {
 private final AccountSecurity auth;
 public AuthController(AccountSecurity auth){this.auth=auth;}
 public record Login(String email,String password){}
 public record Activation(String token,String displayName,String password){}
 @PostMapping("/login") public Map<String,Object> login(@RequestBody Login input){return auth.login(input.email(),input.password());}
 @PostMapping("/accept-invite") public Map<String,String> activate(@RequestBody Activation input){auth.activate(input.token(),input.displayName(),input.password());return Map.of("status","activated");}
 @PostMapping("/logout") public Map<String,String> logout(HttpServletRequest req){auth.logout(ApiAccessFilter.token(req));return Map.of("status","signed_out");}
}
