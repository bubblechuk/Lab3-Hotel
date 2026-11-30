pipeline {
    agent any

    environment {
        DEPLOY_DIR = '/home/bubblechuk/jenkins-deploy'
        JAR_SOURCE = 'target/Lab02-1.0-SNAPSHOT.jar'
        JAR_NAME = 'Lab02-1.0-SNAPSHOT.jar'
    }

    parameters {
        choice(
            name: 'ENVIRONMENT',
            choices: ['dev', 'test'],
            description: 'Выбор окружения для развертывания и запуска (dev или test)'
        )
    }

    stages {
        stage('Validate Config') {
            steps {
                script {
                    def allowedEnvs = ['dev', 'test']
                    if (!allowedEnvs.contains(params.ENVIRONMENT)) {
                        error("Неподдерживаемое окружение: '${params.ENVIRONMENT}'. Разрешены: ${allowedEnvs}")
                    }
                    if (!fileExists('config/dev.properties') || !fileExists('config/test.properties')) {
                        error('Отсутствуют файлы config/dev.properties или config/test.properties')
                    }
                    echo "Окружение подтверждено: ${params.ENVIRONMENT}"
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
                    set -e
                    echo "=== Проверка собранного JAR и зависимостей ==="
                    ls -la "${JAR_SOURCE}"
                    ls -la target/lib | head -n 10
                '''
            }
        }
        stage('Deploy') {
            steps {
                sh '''
                    set -e
                    if [ ! -f "${JAR_SOURCE}" ]; then
                        echo "ОШИБКА: Артефакт ${JAR_SOURCE} не найден!"
                        exit 1
                    fi
                    if [ ! -d "target/lib" ]; then
                        echo "ОШИБКА: Каталог зависимостей target/lib не найден!"
                        exit 1
                    fi
                    if [ ! -f "config/dev.properties" ] || [ ! -f "config/test.properties" ]; then
                        echo "ОШИБКА: Конфигурационные файлы dev.properties или test.properties отсутствуют!"
                        exit 1
                    fi

                    mkdir -p "${DEPLOY_DIR}/config" "${DEPLOY_DIR}/backup" "${DEPLOY_DIR}/lib"

                    if [ -f "${DEPLOY_DIR}/${JAR_NAME}" ]; then
                        cp -f "${DEPLOY_DIR}/${JAR_NAME}" "${DEPLOY_DIR}/backup/previous-${JAR_NAME}"
                        echo "Сохранена предыдущая версия в ${DEPLOY_DIR}/backup/previous-${JAR_NAME}"
                    else
                        echo "Предыдущий ${JAR_NAME} отсутствует — сохранение предыдущей версии пропущено."
                    fi

                    cp -f "${JAR_SOURCE}" "${DEPLOY_DIR}/${JAR_NAME}"
                    cp -f target/lib/*.jar "${DEPLOY_DIR}/lib/"
                    cp -f config/dev.properties "${DEPLOY_DIR}/config/dev.properties"
                    cp -f config/test.properties "${DEPLOY_DIR}/config/test.properties"

                    echo "=== Содержимое каталога развертывания ${DEPLOY_DIR} ==="
                    ls -la "${DEPLOY_DIR}" "${DEPLOY_DIR}/config" "${DEPLOY_DIR}/backup"
                '''
            }
        }
        stage('Run and Verify') {
            steps {
                withCredentials([string(credentialsId: 'hotel-admin-token', variable: 'HOTEL_ADMIN_TOKEN')]) {
                    sh '''
                        set -e
                        CFG_FILE="${DEPLOY_DIR}/config/${ENVIRONMENT}.properties"
                        JAR_TARGET="${DEPLOY_DIR}/${JAR_NAME}"
                        LOG_FILE="run-verify-${ENVIRONMENT}.log"

                        if [ ! -f "${CFG_FILE}" ]; then
                            echo "ОШИБКА: Файл конфигурации ${CFG_FILE} не найден!"
                            exit 1
                        fi
                        if [ ! -f "${JAR_TARGET}" ]; then
                            echo "ОШИБКА: Развернутый JAR ${JAR_TARGET} не найден!"
                            exit 1
                        fi

                        echo "=== Запуск приложения с окружением [${ENVIRONMENT}] из ${DEPLOY_DIR} ==="
                        set +e
                        java -Dapp.config="${CFG_FILE}" -jar "${JAR_TARGET}" < /dev/null > "${LOG_FILE}" 2>&1
                        EXIT_CODE=$?
                        set -e

                        cat "${LOG_FILE}"

                        if [ ${EXIT_CODE} -ne 0 ]; then
                            echo "ОШИБКА: Приложение завершилось с ненулевым кодом: ${EXIT_CODE}"
                            if [ -f "${DEPLOY_DIR}/backup/previous-${JAR_NAME}" ]; then
                                cp -f "${DEPLOY_DIR}/backup/previous-${JAR_NAME}" "${JAR_TARGET}"
                                echo "Выполнен откат ${JAR_TARGET} из резервной копии."
                            fi
                            exit ${EXIT_CODE}
                        fi

                        grep -q "Активное окружение: ${ENVIRONMENT}" "${LOG_FILE}" || {
                            echo "ОШИБКА ПРОВЕРКИ: В выводе не подтверждено активное окружение ${ENVIRONMENT}"
                            exit 1
                        }
                        grep -q "Успешная бронь (комната 101, 2 гостя, 3 суток): true" "${LOG_FILE}" || {
                            echo "ОШИБКА ПРОВЕРКИ: Не выполнен базовый сценарий успешного бронирования"
                            exit 1
                        }

                        if [ "${ENVIRONMENT}" = "dev" ]; then
                            grep -q "Бронь с 3 гостями (комната 102, 3 суток): false" "${LOG_FILE}" || {
                                echo "ОШИБКА ПРОВЕРКИ: В dev ожидался отказ при превышении вместимости (3 гостя > 2)"
                                exit 1
                            }
                        elif [ "${ENVIRONMENT}" = "test" ]; then
                            grep -q "Бронь на 1 сутки (комната 103, 2 гостя): false" "${LOG_FILE}" || {
                                echo "ОШИБКА ПРОВЕРКИ: В test ожидался отказ при нарушении минимального срока (1 сутки < 3)"
                                exit 1
                            }
                        fi

                        echo "=== Smoke Testing для окружения [${ENVIRONMENT}] пройден успешно ==="
                    '''
                }
            }
        }
    }
}
