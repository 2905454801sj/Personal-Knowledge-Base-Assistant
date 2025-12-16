import chromadb
from chromadb.config import Settings

def inspect_db():
    print("Connecting to ChromaDB at ./chroma_db ...")
    # Connect to the persistent database
    client = chromadb.PersistentClient(path="./chroma_db")
    
    # List all collections
    collections = client.list_collections()
    print(f"\nFound {len(collections)} collections:")
    for col in collections:
        print(f" - {col.name}")

    # Inspect 'documents' collection
    try:
        collection = client.get_collection("documents")
        count = collection.count()
        print(f"\nCollection 'documents' has {count} items.")
        
        if count > 0:
            print("\n--- Peeking at first 5 items ---")
            # Peek returns a dict with 'ids', 'embeddings', 'metadatas', 'documents'
            data = collection.peek(limit=5)
            
            # Create a display-friendly format
            for i in range(len(data['ids'])):
                print(f"\n[Item {i+1}]")
                print(f"ID: {data['ids'][i]}")
                print(f"Metadata: {data['metadatas'][i]}")
                print(f"Content (preview): {data['documents'][i][:100]}...")
        else:
            print("\nCollection is empty.")
            
    except Exception as e:
        print(f"\nError accessing collection 'documents': {e}")

if __name__ == "__main__":
    inspect_db()
