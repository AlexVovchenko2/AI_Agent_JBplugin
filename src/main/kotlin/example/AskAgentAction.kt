package example

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.ui.Messages
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import com.google.gson.Gson
import com.google.gson.JsonObject

class AskAgentAction : AnAction() {

    // HTTP-клиент с увеличенным таймаутом (модель может думать долго)
    private val httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    private val gson = Gson()

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR)

        // 1. Получаем выделенный текст (контекст)
        val context = editor?.selectionModel?.selectedText ?: ""

        // 2. Получаем путь к проекту
        val projectPath = project.basePath ?: ""

        // 3. Спрашиваем у пользователя задачу
        val message = Messages.showInputDialog(
            project,
            "Что сделать с этим кодом?",
            "AI Agent",
            null
        ) ?: return

        // 4. Показываем индикатор загрузки
        ApplicationManager.getApplication().invokeLater {
            Messages.showInfoMessage(project, "Агент думает... (это может занять время)", "Запрос отправлен")
        }

        // 5. Асинхронный запрос к Python-серверу
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                // Формируем JSON-тело запроса
                val requestBody = JsonObject()
                requestBody.addProperty("message", message)
                requestBody.addProperty("context", context)
                requestBody.addProperty("project_path", projectPath)

                val request = HttpRequest.newBuilder()
                    .uri(URI.create("http://127.0.0.1:8000/ask"))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofMinutes(5)) // Таймаут 5 минут на генерацию
                    .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(requestBody)))
                    .build()

                val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
                val responseBody = gson.fromJson(response.body(), JsonObject::class.java)

                // 6. Показываем результат в UI
                ApplicationManager.getApplication().invokeLater {
                    if (responseBody.get("status")?.asString == "success") {
                        val answer = responseBody.get("response")?.asString ?: "Пустой ответ"

                        // ✅ МАГИЯ: Принудительно обновляем файловую систему IDEA!
                        // IDEA перечитает все файлы с диска и покажет изменения от Python-агента
                        com.intellij.openapi.vfs.VirtualFileManager.getInstance()
                            .asyncRefresh(null)

                        Messages.showInfoMessage(project, answer, "Ответ AI Агента")
                    } else {
                        // ... код ошибки ...
                    }
                }

            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(
                        project,
                        "Не удалось связаться с агентом. Запущен ли server.py?\n${ex.message}",
                        "Ошибка соединения"
                    )
                }
            }
        }
    }
}