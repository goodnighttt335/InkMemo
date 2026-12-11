
import Foundation

private final class WebDavRedirectPolicy: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

struct WebDavClient {
    struct Version {
        let etag: String?
        let modified: String?

        init(_ response: HTTPURLResponse, fallback: String? = nil) {
            etag = response.value(forHTTPHeaderField: "ETag") ?? fallback
            modified = response.value(forHTTPHeaderField: "Last-Modified")
        }
    }

    struct Download {
        let body: Data?
        let version: Version
    }

    private let base: URL
    private let folders: [String]
    private let authorization: String
    private let session: URLSession

    init(configuration: DavConfiguration, password: String) throws {
        guard let url = URLComponents(string: configuration.server.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme?.lowercased() == "https", let base = url.url, url.host?.isEmpty == false,
              url.user == nil, url.password == nil, url.query == nil, url.fragment == nil else {
            throw InkError("请输入不含账号或参数的 HTTPS 服务器地址。")
        }
        folders = configuration.directory.split(separator: "/")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        guard folders.allSatisfy({ $0 != "." && $0 != ".." && !$0.contains("\\") }) else {
            throw InkError("远端目录包含无效路径。")
        }
        let account = configuration.account.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !account.isEmpty, !account.contains(":"), !password.isEmpty else {
            throw InkError("请填写 WebDAV 账号和第三方应用密码。")
        }
        self.base = base
        authorization = "Basic " + Data("\(account):\(password)".utf8).base64EncodedString()
        let options = URLSessionConfiguration.ephemeral
        options.timeoutIntervalForRequest = 60
        options.timeoutIntervalForResource = 120
        options.urlCache = nil
        options.httpShouldSetCookies = false
        session = URLSession(configuration: options, delegate: WebDavRedirectPolicy(), delegateQueue: nil)
    }

    func close() { session.finishTasksAndInvalidate() }

    private func request(_ segments: [String], method: String, directory: Bool = false) -> URLRequest {
        var url = base
        for (index, segment) in segments.enumerated() {
            url.appendPathComponent(segment, isDirectory: directory || index < segments.count - 1)
        }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData)
        request.httpMethod = method
        request.setValue(authorization, forHTTPHeaderField: "Authorization")
        request.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        return request
    }

    private func file(_ name: String, method: String) -> URLRequest {
        request(folders + name.split(separator: "/").map(String.init), method: method)
    }

    private func check(_ raw: URLResponse) throws -> HTTPURLResponse {
        guard let response = raw as? HTTPURLResponse else { throw InkError("WebDAV 响应无效。") }
        switch response.statusCode {
        case 401, 403: throw InkError("WebDAV 认证或权限错误，请检查应用密码和远端目录。")
        case 412: throw InkError("远端文件已被其他设备更新，请重试同步。")
        default: return response
        }
    }

    func read(_ name: String, limit: Int, etag: String? = nil) async throws -> Download? {
        var request = file(name, method: "GET")
        request.setValue(etag, forHTTPHeaderField: "If-None-Match")
        let (stream, raw) = try await session.bytes(for: request)
        let response = try check(raw)
        switch response.statusCode {
        case 304 where etag != nil: return Download(body: nil, version: Version(response, fallback: etag))
        case 404: return nil
        case 200:
            guard response.expectedContentLength <= Int64(limit) else { throw InkError("\(name) 超过下载大小限制。") }
            var data = Data()
            for try await byte in stream {
                guard data.count < limit else {
                    stream.task.cancel()
                    throw InkError("\(name) 超过下载大小限制。")
                }
                data.append(byte)
            }
            return Download(body: data, version: Version(response))
        default: throw InkError("无法下载 \(name)（HTTP \(response.statusCode)）。")
        }
    }

    func write(_ name: String, data: Data, prior: Version?) async throws -> Version {
        var request = file(name, method: "PUT")
        request.setValue(name.hasSuffix(".gz") ? "application/gzip" : "application/zip", forHTTPHeaderField: "Content-Type")
        if let prior {
            if let etag = prior.etag, !etag.hasPrefix("W/") {
                request.setValue(etag, forHTTPHeaderField: "If-Match")
            } else if let modified = prior.modified {
                request.setValue(modified, forHTTPHeaderField: "If-Unmodified-Since")
            } else {
                throw InkError("服务器未提供可安全更新 \(name) 的版本信息。")
            }
        } else {
            request.setValue("*", forHTTPHeaderField: "If-None-Match")
        }
        let (_, raw) = try await session.upload(for: request, from: data)
        let response = try check(raw)
        guard (200..<300).contains(response.statusCode) else {
            throw InkError("无法上传 \(name)（HTTP \(response.statusCode)）。")
        }
        return Version(response)
    }

    func ensureFolder(_ extra: [String] = []) async throws {
        var path: [String] = []
        for segment in folders + extra {
            path.append(segment)
            let (_, raw) = try await session.data(for: request(path, method: "MKCOL", directory: true))
            let response = try check(raw)
            guard (200..<300).contains(response.statusCode) || response.statusCode == 405 else {
                throw InkError("无法创建远端目录（HTTP \(response.statusCode)）。")
            }
        }
    }
}
