# SidebarManagerPaper

A lightweight, configurable scoreboard sidebar plugin for Paper 26.3, built with Java 25.

## Features

- One server-wide configurable sidebar title and line list.
- Per-player live placeholders, refreshed on a configurable tick interval (20 ticks by default).
- Legacy ampersand colors and hex colors in the form `&#RRGGBB`.
- Optional Vault economy placeholders and PlaceholderAPI expansion support.
- Per-player sidebar visibility preferences saved in `plugins/SidebarManagerPaper/players.yml`.
- Admin controls for reloading, viewing status, and toggling players.

## Requirements

- Paper 26.3
- Java 25
- Optional: Vault + an economy provider; PlaceholderAPI

## Commands

| Command | Permission | Description |
|---|---|---|
| `/sidebar` | — | Show command help |
| `/sidebar toggle` | `sidebar.use` | Toggle your sidebar |
| `/sidebar on` | `sidebar.use` | Show your sidebar |
| `/sidebar off` | `sidebar.use` | Hide your sidebar |
| `/sidebar editor` | `sidebar.admin` | Open the in-game GUI editor for the title and lines |
| `/sidebar reload` | `sidebar.admin` | Reload configuration |
| `/sidebar preview` | `sidebar.admin` | Refresh your current live sidebar |
| `/sidebar info` | `sidebar.admin` | Show plugin and integration status |
| `/sidebar all <on|off>` | `sidebar.admin` | Toggle for all online players |
| `/sidebar player <name> <on|off>` | `sidebar.admin` | Toggle for one online player |

## Built-in placeholders

| Placeholder | Description |
|---|---|
| `%player%` | Player name |
| `%online%` | Online player count |
| `%max_players%` | Maximum player count |
| `%world%` | Current world name |
| `%health%` / `%max_health%` | Current and maximum health |
| `%food%` | Food level |
| `%level%` | Experience level |
| `%ping%` | Player ping |
| `%tps%` | Server 1-minute TPS |
| `%date%` / `%time%` | Formatted server date and time |
| `%vault_balance%` | Formatted balance (Vault) |
| `%vault_balance_raw%` | Numeric balance (Vault) |

When PlaceholderAPI is installed, its placeholders are also resolved after the built-in placeholders.

## Configuration

Edit `plugins/SidebarManagerPaper/config.yml`. Example:

```yaml
enabled: true
refresh-ticks: 20
title: "&6&l SERVER"
lines:
  - "&7&m----------------"
  - "&fPlayer: &a%player%"
  - "&fWorld: &a%world%"
  - "&fOnline: &a%online%&7/&a%max_players%"
  - ""
  - "&fBalance: &a%vault_balance%"
  - "&fPing: &a%ping%ms"
  - "&7&m----------------"
  - "&eplay.example.com"
date-format: "MM/dd/yyyy"
time-format: "hh:mm a"
```

## Build

The GitHub Actions workflow builds with Java 25 and uploads the JAR as the `SidebarManagerPaper` artifact.

You can also build locally with Gradle:

```bash
gradle clean build
```

The JAR is created in `build/libs/`.

## Compatibility note

This is a native Bukkit/Paper scoreboard implementation. Vault and PlaceholderAPI are optional integrations; the plugin remains usable without either dependency.
