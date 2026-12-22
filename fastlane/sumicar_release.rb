require "digest"
require "googleauth"
require "google/apis/androidpublisher_v3"
require "open3"

module SumicarRelease
  PACKAGE = "com.nttng.dev.sumicar"
  # App integrity → App signing → Upload key certificate
  UPLOAD_SHA256 = "13FCC84296ACD4EB37A262C420E4A41A39979BE78BFA5DC5DE7CC724216E61C6"

  def self.capture(*command)
    output, status = Open3.capture2e(*command)
    raise output unless status.success?
    output
  end

  def self.check_signing_key
    dir = ENV.fetch("SUMICAR_KEY_DIR")
    cert, error, status = Open3.capture3(
      "keytool", "-exportcert", "-keystore", File.join(dir, "upload.p12"),
      "-alias", ENV.fetch("SUMICAR_UPLOAD_KEY_ALIAS", "upload"),
      "-storepass:file", File.join(dir, "password"), binmode: true
    )
    raise error unless status.success?
    raise "Upload keystore certificate SHA-256 does not match Play Console" unless
      Digest::SHA256.hexdigest(cert).upcase == UPLOAD_SHA256
  end

  def self.check_bundle(aab, code)
    verification = capture("jarsigner", "-J-Duser.language=en", "-J-Duser.country=US", "-verify", aab)
    raise "Unsigned bundle: #{aab}" unless verification.include?("jar verified.")
    certificate = capture("keytool", "-J-Duser.language=en", "-J-Duser.country=US",
                          "-printcert", "-jarfile", aab)
    signer = certificate[/SHA256:\s*([A-F0-9:]+)/, 1]
    raise "Unexpected AAB signer: #{aab}" unless signer&.delete(":") == UPLOAD_SHA256
    system("python3", "scripts/check-mobile-bundle.py", aab, code.to_s, exception: true)
  end

  def self.previous_bundle(output, code)
    files = if ENV["SUMICAR_PREVIOUS_AAB"]
              [File.expand_path(ENV.fetch("SUMICAR_PREVIOUS_AAB"))]
            else
              Dir.glob(File.join(output, "play/sumicar-*.aab"))
            end
    previous = files.filter_map do |file|
      version = File.basename(file)[/-(\d+)\.aab\z/, 1]&.to_i
      [version, file] if version && version < code && File.file?("#{file}.sha256")
    end.max
    raise "Set SUMICAR_PREVIOUS_AAB to an older sumicar-<name>-<code>.aab with its .sha256" unless previous
    file = previous.last
    raise "Previous AAB checksum mismatch" unless Digest::SHA256.file(file).hexdigest == File.read("#{file}.sha256").strip
    previous
  end

  def self.with_play_state
    service = Google::Apis::AndroidpublisherV3::AndroidPublisherService.new
    File.open(ENV.fetch("SUPPLY_JSON_KEY")) do |key|
      service.authorization = Google::Auth::ServiceAccountCredentials.make_creds(
        json_key_io: key, scope: Google::Apis::AndroidpublisherV3::AUTH_ANDROIDPUBLISHER
      )
    end
    edit = service.insert_edit(PACKAGE).id
    begin
      tracks = service.list_edit_tracks(PACKAGE, edit).tracks || []
      bundles = service.list_edit_bundles(PACKAGE, edit).bundles || []
      apks = service.list_edit_apks(PACKAGE, edit).apks || []
      yield tracks, bundles, apks
    ensure
      service.delete_edit(PACKAGE, edit)
    end
  end

  def self.highest_version(tracks, bundles, apks)
    active = tracks.flat_map { |track| Array(track.releases).flat_map { |r| Array(r.version_codes) } }
    (active + bundles.map(&:version_code) + apks.map(&:version_code)).map(&:to_i).max || 0
  end

  def self.published?(tracks, bundles, track, code, sha256)
    release = tracks.find { |item| item.track == track }
    Array(release&.releases).any? do |item|
      item.status == "completed" && Array(item.version_codes).map(&:to_i).include?(code) &&
        bundles.any? { |bundle| bundle.version_code == code && bundle.sha256&.downcase == sha256 }
    end
  end
end
