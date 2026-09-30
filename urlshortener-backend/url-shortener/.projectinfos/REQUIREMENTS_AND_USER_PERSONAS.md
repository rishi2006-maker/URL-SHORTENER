# URL Shortener Requirements and User Personas

## 1. Project Overview

The URL Shortener system allows users to convert long URLs into short, shareable links. The system should support link creation, redirection, custom aliases, expiry dates, QR code generation, dashboards, and analytics.

The project must also address security and reliability problems commonly found in poorly designed URL shorteners, especially URL enumeration, malicious link hiding, link rot, privacy leakage, and service failure.

## 2. Problem Statement

Long URLs are difficult to share, remember, and track across campaigns, social media, and documents. A URL shortener solves this by generating compact URLs that redirect to the original destination.

However, short URLs can become risky if they are predictable, too short, or treated as secret access keys. Attackers may enumerate possible short codes and discover private or sensitive links. A secure URL shortener must use large token spaces, avoid predictable codes in production, apply rate limiting, detect abuse, and avoid treating the URL itself as the only security mechanism.

## 3. Project Goals

- Create short, readable links from long destination URLs.
- Allow users to choose custom aliases when available.
- Support optional link expiry.
- Redirect users quickly and reliably.
- Track basic click analytics.
- Provide a dashboard for managing created links.
- Generate QR codes for short links.
- Protect the system against enumeration, spam, phishing, and abuse.
- Keep redirects fast even when analytics collection is slow or unavailable.

## 4. Scope

### In Scope

- Short URL creation.
- Custom alias creation.
- URL validation.
- Link expiry.
- Link activation and deactivation.
- Link deletion.
- Redirect from short URL to original URL.
- Click count tracking.
- Analytics dashboard.
- QR code generation.
- Basic user-friendly error handling.
- Security requirements for production design.

### Out of Scope

- Full payment system.
- Enterprise custom domains.
- Advanced team management.
- Browser extension support.
- Public API marketplace.
- Full authentication and authorization implementation, unless added in a later phase.

## 5. Functional Requirements

### FR-1: Create Short URL

The system shall allow a user to enter a valid `http` or `https` URL and generate a short URL.

Acceptance criteria:

- The user cannot submit an empty URL.
- The user cannot submit an invalid URL.
- The generated short link is displayed after successful creation.
- The original long URL is stored with the short code.

### FR-2: Custom Alias

The system shall allow a user to enter an optional custom alias.

Acceptance criteria:

- Alias can contain letters, numbers, and hyphens.
- Alias must not exceed the configured maximum length.
- Alias must be unique.
- If the alias is already taken, the system shows an error.

### FR-3: Link Expiry

The system shall allow a user to set an optional expiry duration for a short link.

Acceptance criteria:

- A link can be created with no expiry.
- A link can be created with a selected expiry period.
- Expired links must not redirect to the original destination.
- The user should see a clear message when a link is expired.

### FR-4: Redirect

The system shall redirect users from a short URL to its original long URL.

Acceptance criteria:

- A valid active short link redirects to the stored destination.
- An invalid, inactive, deleted, or expired link shows a clear error page.
- Production redirects should use `302` when analytics must be tracked reliably.

### FR-5: QR Code

The system shall generate a QR code for every created short link.

Acceptance criteria:

- QR code is visible after link creation.
- QR code points to the short URL.
- QR code can be used for offline sharing.

### FR-6: Dashboard

The system shall provide a dashboard where users can view and manage created links.

Acceptance criteria:

- User can view all created links.
- User can search or filter links.
- User can copy a short link.
- User can open link statistics.
- User can deactivate, reactivate, or delete a link.

### FR-7: Analytics

The system shall track basic analytics for each short link.

Acceptance criteria:

- System tracks total click count.
- System shows analytics for a selected link.
- Advanced analytics may include device type, country, referrer, and hourly activity.
- Analytics collection must not slow down the redirect path in production.

### FR-8: Abuse and Safety Checks

The system shall reduce abuse from malicious or spam links.

Acceptance criteria:

- System validates destination URL format.
- Production system should block known phishing or malicious domains.
- Production system should provide a report abuse mechanism.
- Production system should rate-limit link creation and redirect scanning attempts.

## 6. Non-Functional Requirements

### Performance

- Redirect should be fast and should target under 100 ms in production.
- Link lookup should use caching for high-traffic links.
- Analytics writes should be asynchronous.

### Security

- Short codes must not be easy to guess in production.
- Production short codes should use high-entropy random identifiers.
- The system must avoid treating a short URL as a private access control mechanism.
- Sensitive destination resources must require proper authentication outside the shortener.
- Rate limiting must protect against enumeration attacks.

### Reliability

- The system should continue redirecting even if analytics recording fails.
- Production data should be backed up.
- Broken or expired destination URLs should be handled gracefully.
- Monitoring should detect redirect failures and abnormal traffic spikes.

### Privacy

- The system should collect only necessary analytics data.
- Users should be informed if IP address, device, browser, or referrer data is collected.
- Cookies or long-term tracking should be optional and transparent.

### Usability

- The interface should be simple enough for non-technical users.
- Error messages should be clear and actionable.
- Link creation should require minimal steps.
- Dashboard controls should be easy to find and understand.

## 7. Security Risks and Mitigations

| Risk | Description | Mitigation |
|---|---|---|
| Enumeration attack | Attacker tries many short codes to discover valid links. | Use large random token space, rate limiting, abuse detection, and monitoring. |
| Predictable IDs | Sequential IDs reveal system growth and make scanning easier. | Use non-sequential high-entropy codes in production. |
| Secret URL leakage | Users may think an unlisted URL is private. | Warn users and require authentication for sensitive content. |
| Phishing | Attackers hide harmful URLs behind short links. | Use domain reputation checks, blocklists, and abuse reports. |
| Link rot | Original destination becomes unavailable. | Detect broken links and show friendly error states. |
| Service failure | If the shortener is down, all short links fail. | Use backups, monitoring, caching, and high-availability deployment. |
| Tracking privacy | Click analytics can expose user behavior. | Minimize collected data and provide a privacy policy. |

## 8. User Personas

### Persona 1: Digital Marketing Executive

Name: Ananya Sharma  
Age: 28  
Role: Marketing Executive  
Technical skill: Medium

Goals:

- Create short links for campaigns.
- Track how many people click each link.
- Share links across social media, email, and posters.
- Use QR codes for offline promotions.

Pain points:

- Long URLs look unprofessional.
- Campaign links are hard to compare without analytics.
- Broken links can damage campaign performance.

Needs from the system:

- Fast link creation.
- Custom aliases like `/summer-sale`.
- Click analytics.
- QR code generation.
- Dashboard for managing many links.

### Persona 2: Small Business Owner

Name: Ravi Kumar  
Age: 35  
Role: Local business owner  
Technical skill: Low

Goals:

- Share short links with customers through WhatsApp, flyers, and Instagram.
- Create simple links for product pages, menus, or booking forms.
- Avoid confusing technical steps.

Pain points:

- Long links are hard to type and remember.
- Does not understand complex analytics tools.
- Needs simple copy-and-share behavior.

Needs from the system:

- Very simple form.
- Clear success message.
- Copy button.
- QR code.
- Simple click count.

### Persona 3: Content Creator

Name: Meera Nair  
Age: 24  
Role: Influencer and content creator  
Technical skill: Medium

Goals:

- Share links in bios, captions, and videos.
- Track which links perform best.
- Use readable custom aliases.
- Update or deactivate old links.

Pain points:

- Social platforms limit link space.
- Audience trust decreases when links look suspicious.
- Needs to manage many campaign links.

Needs from the system:

- Branded or readable aliases.
- Link dashboard.
- Link-in-bio support in future.
- Click analytics by source or device.
- Ability to deactivate links.

### Persona 4: System Administrator

Name: Arjun Menon  
Age: 32  
Role: System administrator  
Technical skill: High

Goals:

- Keep the shortener reliable and secure.
- Prevent abuse, spam, and enumeration attacks.
- Monitor traffic and system health.
- Ensure backups and recovery are available.

Pain points:

- Attackers may scan short code space.
- Phishing links can damage platform reputation.
- High redirect traffic can overload the system.

Needs from the system:

- Rate limiting.
- Abuse detection.
- Logs and monitoring.
- Backup and recovery plan.
- Secure short code generation.

### Persona 5: Student or Project Evaluator

Name: Professor Iyer  
Age: 45  
Role: Faculty evaluator  
Technical skill: High

Goals:

- Understand the project requirements clearly.
- Evaluate whether the system handles real-world URL shortener problems.
- Check whether the student understands security, scalability, and analytics.

Pain points:

- Many student projects only create short links without discussing risks.
- Sequential IDs and weak security are often ignored.
- Architecture decisions are not always explained.

Needs from the system:

- Clear requirements.
- Security explanation.
- System design reasoning.
- Demonstration of core features.
- Explanation of future production improvements.

## 9. MVP Requirements

The minimum viable product should include:

- Create short URL.
- Validate destination URL.
- Optional custom alias.
- Optional expiry.
- Redirect short URL.
- Show error for invalid or expired links.
- Show generated short link.
- Copy short link.
- Generate QR code.
- Dashboard with created links.
- Basic click count.

## 10. Future Enhancements

- User authentication.
- Team accounts.
- Custom domains.
- Link-in-bio pages.
- Advanced analytics by country, device, referrer, and time.
- Malicious URL scanning.
- Public API.
- Webhooks.
- Bulk link creation.
- Export analytics as CSV.
- Backend implementation with PostgreSQL, Redis, and async analytics queue.

## 11. Viva or Interview Summary

This project is not only about making long URLs shorter. A production-quality URL shortener must also handle security, privacy, reliability, and scale.

The main engineering lesson is that poorly designed short URLs can be enumerated. If short codes are predictable or too small, attackers can brute-force valid URLs. The solution is to use large random token spaces, rate limiting, abuse detection, and proper authentication for sensitive resources.
