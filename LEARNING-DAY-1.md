# Day 1: Clone, Understand, Change, Push

This project is a Java full-stack sample:

- Backend: Spring Boot
- Frontend: React + TypeScript
- Build: Maven wrapper and npm wrapper
- Database for local Docker services: MySQL
- Docker files: `src/main/docker`

## 1. Check Tools

Run these from the project folder:

```powershell
git --version
java -version
node --version
docker --version
aws --version
```

Current machine status:

- Git: installed
- Java: installed, JDK 17 found
- Node: installed
- Docker: not found in PATH
- AWS CLI: not found in PATH

Docker and AWS CLI are needed later for container and AWS deployment.

## 2. Understand The Repository

Always inspect these first:

```powershell
git remote -v
git branch --show-current
Get-Content README.md -TotalCount 80
Get-Content package.json -TotalCount 100
Get-ChildItem src\main\docker
```

Meaning:

- `git remote -v` tells where the code came from.
- `git branch --show-current` tells which branch you are on.
- `README.md` tells how the maintainers expect the app to run.
- `package.json` tells frontend and helper commands.
- `src\main\docker` tells what container support already exists.

## 3. Important Commands In This Repo

Install frontend dependencies:

```powershell
.\npmw.cmd install
```

Start backend:

```powershell
.\npmw.cmd run backend:start
```

Start frontend:

```powershell
.\npmw.cmd run start
```

Build production jar:

```powershell
.\mvnw.cmd -Pprod clean verify
```

Build Docker image:

```powershell
.\npmw.cmd run java:docker
```

Run full Docker Compose app:

```powershell
docker compose -f src/main/docker/app.yml up -d
```

Stop full Docker Compose app:

```powershell
docker compose -f src/main/docker/app.yml down
```

## 4. Make A First Local Change

For learning, change a harmless file first. This file itself is our first change.

Check status:

```powershell
git status
```

Stage the change:

```powershell
git add LEARNING-DAY-1.md
```

Commit:

```powershell
git commit -m "Add day 1 learning notes"
```

## 5. Push To Your Own GitHub Repo

Do not push to the original JHipster repo. You do not own it.

Create a new empty GitHub repository in your GitHub account, for example:

```text
jhipster-sample-app-react-practice
```

Then replace the original remote:

```powershell
git remote -v
git remote rename origin upstream
git remote add origin https://github.com/<your-username>/jhipster-sample-app-react-practice.git
git remote -v
```

Push your branch:

```powershell
git push -u origin main
```

Now your repo has:

- the cloned open-source project
- your local learning change
- your own GitHub remote

## 6. If Push Fails

Authentication failed:

```powershell
git credential-manager github login
git push -u origin main
```

Remote already exists:

```powershell
git remote set-url origin https://github.com/<your-username>/<repo>.git
```

Rejected because GitHub repo already has commits:

```powershell
git pull origin main --allow-unrelated-histories
git push -u origin main
```

Wrong account:

```powershell
git remote -v
git config user.name
git config user.email
```

## 7. What You Should Be Able To Say From Memory

Clone means downloading a Git repository with its history.

Remote means the online Git location, usually GitHub.

Origin usually means your main push/pull remote.

Upstream usually means the original open-source repo you cloned from.

Commit means a saved local checkpoint.

Push means uploading local commits to GitHub.

Pull means downloading remote changes into your local branch.

The safe open-source workflow is:

```text
clone original repo -> rename original as upstream -> add your repo as origin -> commit -> push to origin
```
