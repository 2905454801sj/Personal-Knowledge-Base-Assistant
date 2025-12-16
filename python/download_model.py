import os
from modelscope import snapshot_download

def download_model():
    model_id = os.getenv('EMBEDDING_MODEL_ID', 'BAAI/bge-m3')
    print(f"Downloading model '{model_id}' from ModelScope...")
    try:
        model_dir = snapshot_download(model_id)
        print(f"Model successfully downloaded to: {model_dir}")
        
        # Save the path to a file so other scripts can read it
        with open('model_path.txt', 'w') as f:
            f.write(model_dir)
            
        print("Model path saved to model_path.txt")
        return model_dir
    except Exception as e:
        print(f"Failed to download model: {e}")
        return None

if __name__ == "__main__":
    download_model()
