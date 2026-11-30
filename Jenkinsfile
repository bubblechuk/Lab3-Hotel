pipeline {
    agent any

    parameters {
        choice(
            name: 'APP_ENV',
            choices: ['dev', 'test'],
            description: 'Выбор окружения конфигурации (dev или test)'
        )
    }

    stages {
        stage('Validate Config') {
            steps {
                script {
                    def allowedEnvs = ['dev', 'test']
                    if (!allowedEnvs.contains(params.APP_ENV)) {
                        error("Неподдерживаемое окружение: '${params.APP_ENV}'. Разрешены только: ${allowedEnvs}")
                    }
                    def configPath = "config/${params.APP_ENV}.properties"
                    if (!fileExists(configPath)) {
                        error("Файл конфигурации не найден: ${configPath}")
                    }
                    echo "Выбрано корректное окружение: ${params.APP_ENV} (${configPath})"
                }
            }
        }
        stage('Build') {
            steps {
                sh 'mvn compile'
            }
        }
        stage('Static Analysis') {
            steps {
                sh 'mvn checkstyle:check'
            }
        }
        stage('Test') {
            steps {
                sh 'mvn test'
            }
        }
        stage('Package') {
            steps {
                sh 'mvn package -DskipTests'
            }
        }
        stage('Verify JAR') {
            steps {
                sh '''
                    echo "=== Проверка наличия собранного JAR-файла ==="
                    ls -la target/*.jar

                    if ls target/*.jar 1> /dev/null 2>&1; then
                        echo "УСПЕХ: JAR-файл успешно найден в каталоге target!"
                    else
                        echo "ОШИБКА: JAR-файл не найден!"
                        exit 1
                    fi
                '''
            }
        }
        stage('Verify Config') {
            steps {
                withCredentials([string(credentialsId: 'hotel-admin-token', variable: 'HOTEL_ADMIN_TOKEN')]) {
                    sh '''
                        java -Dapp.config=config/${APP_ENV}.properties -jar target/Lab02-1.0-SNAPSHOT.jar
                    '''
                }
            }
        }
    }
}