package com.leadorbit.web;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public terms of service HTML for Meta App Dashboard and product footers.
 * Implemented as a RestController so it does not depend on Thymeleaf deploy state.
 */
@RestController
public class TermsController {

  private static final String HTML =
      """
      <!DOCTYPE html>
      <html lang="en">
      <head>
        <meta charset="utf-8"/>
        <meta name="viewport" content="width=device-width, initial-scale=1"/>
        <title>Terms of Service — LeadOrbit</title>
        <style>
          body{font-family:system-ui,sans-serif;max-width:720px;margin:2rem auto;padding:0 1rem;line-height:1.5;color:#111}
          h1,h2{letter-spacing:-.02em} .muted{color:#666}
        </style>
      </head>
      <body>
        <h1>Terms of Service</h1>
        <p class="muted">Last updated: 3 December 2026</p>
        <h2>Agreement</h2>
        <p>By creating a LeadOrbit account or using the service, you agree to these Terms of Service.
        If you use LeadOrbit on behalf of an organization, you confirm you are authorized to bind
        that organization.</p>
        <h2>The service</h2>
        <p>LeadOrbit provides a real-estate marketing, lead capture, and CRM workspace, including
        optional Meta (Facebook) ads features.</p>
        <h2>Meta / Facebook integrations</h2>
        <p>When you connect Meta, you authorize LeadOrbit to use Facebook Login for Business and the
        Marketing API with the permissions you approve. Advertising spend is billed by Meta to your
        own Ad Account. You remain responsible for campaign content, targeting, spend, and compliance.</p>
        <h2>Acceptable use</h2>
        <p>Do not misuse the service, attempt unauthorized access, or use LeadOrbit for unlawful
        advertising or deceptive lead generation.</p>
        <h2>Privacy</h2>
        <p>How we handle personal data is described in our
        <a href="/privacy">Privacy Policy</a>.</p>
        <h2>Contact</h2>
        <p>Questions: <a href="mailto:mehr.rohit86@gmail.com">mehr.rohit86@gmail.com</a></p>
      </body>
      </html>
      """;

  @GetMapping(value = {"/terms", "/terms-of-service"}, produces = MediaType.TEXT_HTML_VALUE)
  public String terms() {
    return HTML;
  }
}
