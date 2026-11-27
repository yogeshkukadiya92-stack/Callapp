# CallFlow UI/UX Redesign Plan (based on 2 sample videos)

Data, sync and business logic stay the same. Only screens, layout and navigation change.

## 0. Common design system
- Light grey background, white rounded cards, one blue primary colour.
- Call colours: Incoming = green, Outgoing = orange, Missed/Rejected = red.
- Large page title at top-left; ← back + title + Excel icon on inner pages.
- Red permission banner "Some required permissions are missing… Tap here" on main tabs (opens Permissions).
- All choices open as bottom sheets (Select Duration, Sort By); multi-select lists open as full pages (Select Status, Select Tags) with Search + Done.
- One shared "Filter By" full-screen pattern with "Reset All" at top and big "Apply (n)" button at bottom.
- Chip row under title: `Filter (n)` · `Sort By ▾` · quick filter ▾.

## 1. Bottom navigation
Call History · Analytics · My Leads · Contacts (Follow-ups) · Menu

## 2. Analytics
- Filter chips: Filter · Today ▾ · Call Method ▾, then 📅 date range line.
- Tabs: Summary | Analysis.
- Summary 2-column cards (icon, count, duration): Total, Incoming, Outgoing, Missed, Rejected, Never Attended, Not Picked by Client, Unique, Connected, Unique Connected, Working Hours, Idle Time.
- Tap a card → filtered call list (section 4).
- Analysis: donut chart with % + table (Calls, Duration, Total) + Excel export.

## 3. Analytics Filter By
- Left rail: Duration · Call Method · Exclude Numbers (✓ when set).
- Right: Today/Yesterday/Week/Month/Custom/All Time; SIM 1/SIM 2/WhatsApp; Exclude numbers Yes/No.

## 4. Call list (from Analytics cards / Call History)
- Chips: Filter · Sort By (Earliest/Latest/Shortest/Longest) · date ▾.
- Card: avatar, name, number, time, duration (Rang Xs); action row Call · WhatsApp · Copy · SMS · ⋮; "Tap here to add notes" inline.

## 5. Work & Idle Time Sheet (new)
- Day header with total working + idle time.
- Timeline of Working Slot (time, working time, calls) and Idle Slot (time, idle time). Excel export.
- New calculation from call log (gap between calls = idle).

## 6. My Leads (from video 2)
- Title "My Leads" + refresh icon at top-right.
- Top tabs with counts: **Due (594) · Scheduled (4) · My Leads (0)**.
- Due tab: grouped by date header (e.g. "20 Nov 2026").
- Lead card:
  - Avatar, name, phone, lead id (#39984).
  - Two columns: Status, Reminder At | No. of Attempts, Assigned on, Created on, Modified on.
  - "Last Call Details": caller name, number, date, duration (Rang Xs).
  - Last note in grey pill.
  - "Additional Info" row (Company Name, Email, City…) – expandable.
- Floating blue "+" button to add lead.
- Empty state "No leads data available"; loading spinner.
- Chips: Filter · Sort By ▾ · First Name ▾ (sort/search field).

## 7. Leads Filter By (from video 2)
- Text fields: First Name, Last Name, Phone/Alternate Phone, Serial Number.
- Created Date range picker 📅.
- Checkbox "View 'Not Contacted Leads'".
- Status › → Select Status page (search + checkbox list + Done).
- Tags › → Select Tags page (search + checkbox list + Done).
- More fields: Company Name, Email, City, State, Description, Source, Occupation, No. of Employees, Business Type, plus every custom form question (shown automatically from lead fields).
- Apply (n) shows count of active filters.

## 8. Call History
- Same card as section 4, grouped by date, with Today/Filter chips.

## 9. Menu
- List rows with icon + ›: Profile, Sync status (own page), SIM preference, Notifications, Permissions, Appearance, Logout.

## Implementation order
1. Design system + bottom nav + permission banner
2. Analytics Summary/Analysis + filter + duration sheet
3. Call list + Sort By + Call History
4. Work & Idle Time sheet
5. My Leads tabs + new lead card
6. Leads Filter By + Select Status/Tags
7. Menu + Sync status page
Screenshot from emulator after each step.
