# CODEBASE OVERVIEW

This document provides a comprehensive architectural overview of the project, designed to help new agents and developers quickly understand the structure, purpose, and key components of the codebase.

## 1. High-Level Architecture Overview

The project follows a modular, feature-driven architecture, characteristic of modern Single Page Applications (SPAs). The application is structured around distinct domains (entities) and functional features.

**Purpose:** The application appears to be a comprehensive platform for managing educational or professional development processes, involving concepts like Projects, Competencies, Checkpoints, and User profiles. It facilitates the interaction between various participants (e.g., Students, Mentors, Moderators) within a structured environment.

**Main Components & Interaction:**
*   **Entities (`src/entities/`):** This layer defines the core business logic and data models for every domain (e.g., `User`, `Project`, `Competency`). It acts as the single source of truth for data structures.
*   **Features (`src/features/`):** This layer encapsulates specific, self-contained user workflows (e.g., `create-project`, `auth`, `my-profile`). Features interact with the `Entities` layer to perform actions and manage state specific to their workflow.
*   **Pages (`src/pages/`):** These serve as the top-level views or routes, coordinating components and features to render a complete screen for the user.
*   **Shared (`src/shared/`):** This layer provides reusable utility functions, global constants, and common UI components, ensuring consistency across the application.
*   **Application Core (`src/app/`):** This handles the application bootstrap, global state management, and routing configuration.

**Interaction Flow:** A user navigates to a specific **Page** (`src/pages/`). The page utilizes a **Feature** (`src/features/`) to handle the task. The feature interacts with the relevant **Entity** domain (e.g., `src/entities/project/`) to fetch, manipulate, or persist data, adhering to defined **Models** (`src/entities/*/model/types.ts`).

## 2. Code Structure Map

The codebase is organized into several key directories, each serving a specific architectural purpose:

*   **`src/app/`**:
    *   `App.tsx`, `main.tsx`: Application entry points and bootstrapping.
    *   `providers/`: Contains global providers (e.g., `auth-bootstrap`) for application-wide services.
    *   `router/`: Handles application routing, including protected and role-based routes (`ProtectedRoute.tsx`, `RoleRoute.tsx`).
*   **`src/entities/`**: The domain layer, grouping all core business objects.
    *   `user/`, `project/`, `competency/`, `tag/`, etc.: Each subdirectory represents a distinct domain.
    *   `model/`: Contains the data structures (TypeScript interfaces/types) for each domain.
    *   `api/`: Contains API interaction logic specific to that domain.
    *   `ui/`: Contains domain-specific components.
*   **`src/features/`**: Contains complex, workflow-specific modules.
    *   `auth/`, `create-project/`, `my-profile/`: Modules dedicated to specific user journeys.
    *   `model/` within features: May contain local state management or wizard logic (e.g., `useProjectWizard.ts`).
*   **`src/pages/`**: The presentation layer's entry points, mapping URLs to UI views.
    *   `catalog-layout/`, `my-profile/`: Specific page components.
*   **`src/shared/`**: The utility and reusable resource layer.
    *   `ui/`: A large library of generic and reusable UI components.
    *   `lib/`: Contains common helper functions and utilities.
    *   `types/`: Global type definitions.
    *   `config/`: Global application configuration constants.
*   **`src/styles/`**: Global and domain-specific styling definitions (`globals.css`, `variables.css`).
*   **`public/` & `dist/`**: Static assets and compiled output files.

## 3. Core Entities and Models

The application defines several core entities, each with a corresponding model definition located in `src/entities/*/model/types.ts`.

| Entity/Domain | Description | Model Definition Location |
| :--- | :--- | :--- |
| **User** | Represents a system user, their profile, and related data. | `src/entities/user/model/types.ts` |
| **Project** | Represents a defined project within the system. | `src/entities/project/model/types.ts` |
| **Competency** | Represents a skill or competency required/tracked. | `src/entities/competency/model/types.ts` |
| **Tag** | Used for categorizing or labeling entities. | `src/entities/tag/model/types.ts` |
| **Checkpoint** | Represents milestones or progress checks within a process. | `src/entities/checkpoint/model/types.ts` |
| **Application** | Represents a formal application process. | `src/entities/application/model/types.ts` |
| **Partner** | Represents external or associated parties. | `src/entities/partner/model/types.ts` |
| **Skill** | A granular representation of a capability. | `src/entities/skill/model/types.ts` |
| **Complaint** | Represents formal complaints within the system. | `src/entities/complaint/model/types.ts` |
| **Draft** | Likely holds temporary or unsaved data states. | `src/entities/draft/model/types.ts` |
| **Platforms** | Represents various platforms or environments. | `src/entities/platforms/model/types.ts` |

## 4. Key Technologies

*   **Framework:** React (indicated by `.tsx` files and component-based structure).
*   **Language:** TypeScript (indicated by `.ts` and `tsconfig.json`).
*   **Build Tool:** Vite (indicated by `vite.config.ts`).
*   **Styling:** CSS (indicated by `.css` files), likely utilizing a utility-first framework like Tailwind CSS, given the modern structure and component naming conventions.
*   **State Management/Architecture:** A modular, component-based pattern utilizing hooks and context providers (indicated by `src/app/providers/`).