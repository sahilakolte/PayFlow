pipeline {
    agent any

    triggers {
        githubPush()
        // fallback if the github webhook can't reach jenkins
        pollSCM('H/2 * * * *')
    }

    parameters {
        // integration test (compose stack + e2e) times out on the dev laptop, so it is off by default.
        // tick RUN_IT in "Build with Parameters" to run it (e.g. for the demo)
        booleanParam(name: 'RUN_IT', defaultValue: false, description: 'Run the docker compose integration test stage')
    }

    options {
        timestamps()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        timeout(time: 45, unit: 'MINUTES')
    }

    environment {
        // minikube runs on this machine, vault and the ingress are reached through its ip
        MINIKUBE_IP = '192.168.49.2'
        VAULT_ADDR  = "http://${MINIKUBE_IP}:30820"
        DOCKERHUB_USER = 'sahilakolte'
        COMPOSE_PROJECT_NAME = 'payflow-ci'
        COMPOSE_FILE = 'docker-compose.yml:compose.observability.yml'
        RISK_ENABLED = 'true'
        DASHBOARD_PORT = '19300'
        ELASTICSEARCH_PORT = '19200'
        KIBANA_PORT = '19561'
        LOGSTASH_TEST_PORT = '19550'
        // different host ports so CI doesn't clash with a local compose stack
        PAYMENTS_PORT = '19180'
        LEDGER_PORT   = '19181'
        WEBHOOKS_PORT = '19182'
        RABBIT_UI_PORT = '19172'
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
                script {
                    env.TAG = sh(script: 'git rev-parse --short HEAD', returnStdout: true).trim()
                }
                sh 'git log -1 --oneline'
            }
        }

        stage('Unit tests') {
            parallel {
                stage('payments-api') {
                    steps { dir('payments-api') { sh 'mvn -B verify' } }
                }
                stage('ledger-service') {
                    steps { dir('ledger-service') { sh 'mvn -B verify' } }
                }
                stage('webhook-dispatcher') {
                    steps { dir('webhook-dispatcher') { sh 'mvn -B verify' } }
                }
                stage('risk-service') {
                    steps {
                        sh """
                            mkdir -p risk-service/reports
                            docker build --target test -t payflow-risk-check:${TAG} risk-service
                            docker run --rm --user \$(id -u):\$(id -g) -e COVERAGE_FILE=/reports/.coverage \
                                -v "\$WORKSPACE/risk-service/reports:/reports" payflow-risk-check:${TAG} \
                                -p no:cacheprovider --junitxml=/reports/junit.xml --cov=app --cov=scoring \
                                --cov-report=term-missing --cov-report=xml:/reports/cobertura.xml
                        """
                    }
                }
                stage('merchant-dashboard') {
                    steps {
                        sh """
                            mkdir -p merchant-dashboard/reports
                            docker build --target test -t payflow-dashboard-check:${TAG} merchant-dashboard
                            docker run --rm \
                                -v "\$WORKSPACE/merchant-dashboard/reports:/reports" payflow-dashboard-check:${TAG} \
                                npm test -- --reporter=junit --outputFile=/reports/junit.xml
                        """
                    }
                }
            }
            post {
                always {
                    junit testResults: '*/target/surefire-reports/*.xml, */reports/junit.xml', allowEmptyResults: true
                    archiveArtifacts artifacts: '*/target/site/jacoco/**, risk-service/reports/cobertura.xml', allowEmptyArchive: true
                }
            }
        }

        stage('Build images') {
            steps {
                sh 'docker compose build'
            }
        }

        stage('Integration test') {
            when { expression { params.RUN_IT } }
            steps {
                sh 'docker compose up -d --wait --wait-timeout 240'
                sh '''
                    PAYMENTS_URL=http://localhost:$PAYMENTS_PORT \
                    LEDGER_URL=http://localhost:$LEDGER_PORT \
                    WEBHOOKS_URL=http://localhost:$WEBHOOKS_PORT \
                    DASHBOARD_URL=http://localhost:$DASHBOARD_PORT EXPECT_RISK=true \
                    python3 scripts/e2e_test.py
                    python3 tests/observability/check_live_logs.py --elasticsearch http://127.0.0.1:$ELASTICSEARCH_PORT
                    python3 tests/observability/test_leak_guard.py --elasticsearch http://127.0.0.1:$ELASTICSEARCH_PORT --logstash-port "$LOGSTASH_TEST_PORT"
                    KIBANA_URL=http://127.0.0.1:$KIBANA_PORT sh observability/import-dashboards.sh
                '''
                sh 'python3 scripts/ledger_gate.py --payments-url http://localhost:$PAYMENTS_PORT --ledger-url http://localhost:$LEDGER_PORT --timeout 60'
            }
            post {
                always {
                    sh 'docker compose logs --no-color > compose.log || true'
                    archiveArtifacts artifacts: 'compose.log', allowEmptyArchive: true
                    sh 'docker compose down -v --remove-orphans || true'
                }
            }
        }

        stage('Push to Docker Hub') {
            steps {
                // docker hub token is read from vault, not stored in jenkins
                withVault(configuration: [vaultUrl: env.VAULT_ADDR, vaultCredentialId: 'vault-approle', engineVersion: 2],
                          vaultSecrets: [[path: 'secret/payflow/jenkins', engineVersion: 2, secretValues: [
                              [envVar: 'DOCKERHUB_TOKEN', vaultKey: 'dockerhub_token']]]]) {
                    sh '''
                        echo "$DOCKERHUB_TOKEN" | docker login -u "$DOCKERHUB_USER" --password-stdin
                        for img in $(docker images --format '{{.Repository}}:{{.Tag}}' | grep "^$DOCKERHUB_USER/payflow-.*:$TAG$"); do
                            repo=${img%:*}
                            docker tag "$img" "$repo:latest"
                            docker push "$img"
                            docker push "$repo:latest"
                        done
                    '''
                }
            }
            post {
                always { sh 'docker logout || true' }
            }
        }

        stage('Deploy + zero double charge') {
            parallel {
                stage('Rolling deploy') {
                    steps {
                        dir('ansible') {
                            sh 'ansible-playbook deploy.yml -e image_tag=$TAG'
                        }
                    }
                }
                stage('Zero double charge test') {
                    steps {
                        // fire payments with retried idempotency keys while pods are being replaced
                        withVault(configuration: [vaultUrl: env.VAULT_ADDR, vaultCredentialId: 'vault-approle', engineVersion: 2],
                                  vaultSecrets: [[path: 'secret/payflow/merchant', engineVersion: 2, secretValues: [
                                      [envVar: 'API_KEY', vaultKey: 'api_key']]]]) {
                            sh '''
                                docker run --rm --network host -v "$WORKSPACE/tests/k6:/scripts:ro" grafana/k6:0.54.0 run \
                                    -e BASE_URL=http://$MINIKUBE_IP -e HOST_HEADER=payflow.local \
                                    -e API_KEY="$API_KEY" -e RUN_ID=build$BUILD_NUMBER \
                                    -e DURATION=120s -e VUS=5 /scripts/zero-double-charge.js
                            '''
                        }
                    }
                }
            }
        }

        stage('Ledger gate') {
            steps {
                script {
                    // /internal and the ledger are not on the ingress, so port-forward to them
                    sh '''
                        kubectl -n payflow port-forward svc/payments-api 19280:80 > pf-payments.log 2>&1 &
                        echo $! > pf.pids
                        kubectl -n payflow port-forward svc/ledger-service 19281:80 > pf-ledger.log 2>&1 &
                        echo $! >> pf.pids
                        sleep 4
                    '''
                    int rc = sh(script: 'python3 scripts/ledger_gate.py --payments-url http://localhost:19280 --ledger-url http://localhost:19281',
                                returnStatus: true)
                    if (rc != 0) {
                        echo 'Ledger gate failed, rolling back'
                        dir('ansible') {
                            sh 'ansible-playbook rollback.yml'
                        }
                        error('Money check failed after deploy, release was rolled back')
                    }
                }
            }
            post {
                always {
                    sh 'kill $(cat pf.pids) 2>/dev/null || true'
                }
            }
        }
    }

    post {
        success {
            echo "PayFlow ${env.TAG} is live"
        }
        always {
            sh 'docker image prune -f || true'
        }
    }
}
